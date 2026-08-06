package dev.kaif.island

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import rikka.shizuku.Shizuku

/** How the island is shown. WHAT it shows is decided by track priority. */
enum class IslandMode { HIDDEN, COLLAPSED, EXPANDED }

/** Which track owns the collapsed pill. Call outranks all; timer outranks torch outranks media. */
enum class Track { CALL, CHARGE, LOW_BATTERY, NOTIF, TIMER, TORCH, MEDIA }

/**
 * Owns the overlay window. Invisible-when-idle is literal: in HIDDEN there is
 * no window in the hierarchy at all — addView on show, removeView on retract.
 */
class IslandService : Service() {

    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val handler = Handler(Looper.getMainLooper())

    private val queue = ArrayDeque<IslandNotif>()
    private var mode = IslandMode.HIDDEN
    private var view: TapCatcher? = null
    private var owner: OverlayOwner? = null

    private val current = mutableStateOf<IslandNotif?>(null)
    private val uiMode = mutableStateOf(IslandMode.HIDDEN)
    private val uiTrack = mutableStateOf(Track.NOTIF)
    private val timer = mutableStateOf<TimerInfo?>(null)
    private val call = mutableStateOf<CallInfo?>(null)
    private var callWatcher: CallWatcher? = null
    /** Survives the ringing notification being removed on answer. */
    private var lastCaller: CallInfo? = null
    private var inCallAudio = false

    /**
     * Audio mode is the only reliable "this call is connected" signal — see
     * [CallWatcher]. On connect, promote whatever the ringing notification told
     * us into a connected call and start the clock from now; the app's own
     * notification is gone by then and cannot be asked.
     */
    private fun onCallAudio(connected: Boolean) {
        inCallAudio = connected
        if (connected) {
            call.value = connectedFromLastCaller() ?: call.value
            startTickingIfNeeded()
        } else {
            // Audio dropped: the call is over, whatever the shade still shows.
            call.value = null
            lastCaller = null
            if (!needsTicking()) stopTicking()
        }
        reconcile()
    }

    private fun connectedFromLastCaller(): CallInfo? = lastCaller?.let {
        if (it.incoming) it.copy(incoming = false, startedAt = System.currentTimeMillis())
        else it
    }
    private val tick = mutableStateOf(0L)
    private val initialPage = mutableStateOf(0)
    private val cutout = mutableStateOf<Rect?>(null)

    /**
     * Display rotation, so the pill can stay welded to the camera.
     *
     * The overlay lives in the display's rotated coordinate space, so in
     * landscape `TOP|CENTER_HORIZONTAL` is the long edge — nowhere near the
     * lens. The camera edge moves to the left at ROTATION_90 and to the right
     * at ROTATION_270, and the pill has to follow it.
     */
    private val displayRotation = mutableStateOf(Surface.ROTATION_0)

    private fun currentRotation(): Int =
        getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

    private fun isLandscape() =
        displayRotation.value == Surface.ROTATION_90 || displayRotation.value == Surface.ROTATION_270
    // Seeded from resources: insets only arrive after the first window is added,
    // so without this the very first pill would size itself from zero.
    private val statusBarPx by lazy {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        mutableStateOf(if (id > 0) resources.getDimensionPixelSize(id) else dp(24))
    }
    private val media = mutableStateOf<MediaInfo?>(null)
    private var mediaWatcher: MediaWatcher? = null
    private val torch = mutableStateOf<TorchInfo?>(null)
    private var torchWatcher: TorchWatcher? = null
    // Transient, like a notification: announces the cable going in, then leaves
    private val charge = mutableStateOf<ChargeInfo?>(null)
    private var chargeWatcher: ChargeWatcher? = null
    // Transient in the same way, in the other direction: the battery running out
    private val lowBattery = mutableStateOf<LowBatteryInfo?>(null)
    private var lowBatteryWatcher: LowBatteryWatcher? = null

    // Expanded times out to the pill, not to nothing, while a track is ongoing
    private val retract = Runnable { collapse() }

    /**
     * Screen came on, or the phone was unlocked. Flush the queue AND reconcile.
     *
     * It used to be `if (HIDDEN) showNext() else reconcile()`, which quietly lost
     * every ongoing track: showNext() returns immediately when the queue is empty
     * and nothing then reconciled, so a call, timer or music that started while
     * the screen was off never appeared when it came back. The call track hit
     * this every time, because the proximity sensor blanks the screen the moment
     * the phone goes to your ear.
     */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            showNext()
            if (mode == IslandMode.HIDDEN) reconcile()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(FG_ID, foregroundNotification())
        registerReceiver(unlockReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        IslandBus.sink = { n -> handler.post { enqueue(n) } }
        IslandBus.timerSink = { t ->
            handler.post {
                timer.value = t
                if (!needsTicking()) stopTicking()
                reconcile()
            }
        }
        IslandBus.callSink = { c ->
            handler.post {
                // Remember who is calling even after the notification goes. On
                // answer, the ringing notification is removed and many apps post
                // nothing recognisable in its place, so this is the only thing
                // left to name the connected call with.
                if (c != null) lastCaller = c
                call.value = when {
                    c != null -> c
                    // Notification gone but audio still says connected: the call
                    // is very much alive. Keep it, as a connected call.
                    inCallAudio -> connectedFromLastCaller()
                    else -> null
                }
                if (!needsTicking()) stopTicking()
                reconcile()
            }
        }
        callWatcher = CallWatcher(this) { connected ->
            handler.post { onCallAudio(connected) }
        }.also { it.start() }
        mediaWatcher = MediaWatcher(this) { info ->
            handler.post { media.value = info; reconcile() }
        }.also { it.start() }
        displayRotation.value = currentRotation()
        getSystemService(DisplayManager::class.java)
            ?.registerDisplayListener(displayListener, handler)
        torchWatcher = TorchWatcher(this) { info ->
            handler.post { torch.value = info; reconcile() }
        }.also { it.start() }
        chargeWatcher = ChargeWatcher(this) { info ->
            handler.post { showCharging(info) }
        }.also { it.start() }
        lowBatteryWatcher = LowBatteryWatcher(this) { info ->
            handler.post { showLowBattery(info) }
        }.also { it.start() }
        hideStatusBarIcons()
    }

    /**
     * Clear the notification icons out of the strip, if Shizuku is up.
     *
     * The listener is the point of this, not the immediate attempt: the flag dies
     * on every reboot, and on an unrooted phone Shizuku has to be restarted by
     * hand afterwards. Re-applying the moment its binder appears reduces the
     * whole routine to "open Shizuku" — no cable, nothing else to remember.
     */
    private fun hideStatusBarIcons() {
        runCatching { StatusBarHider.apply() }
        runCatching { Shizuku.addBinderReceivedListenerSticky(shizukuListener) }
    }

    private val shizukuListener = Shizuku.OnBinderReceivedListener {
        handler.post {
            Log.i(TAG, "Shizuku available — re-applying status bar flag")
            runCatching { StatusBarHider.apply() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    /**
     * Rotation moves the camera to a different edge, so the window has to be
     * re-laid-out.
     *
     * `Service.onConfigurationChanged` is NOT enough: verified on device, it
     * never fired while the display went to ROTATION_90 behind a rotation-locked
     * launcher. The display itself is the thing that actually rotated, so watch
     * the display.
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            handler.post { applyRotation() }
        }
    }

    private fun applyRotation() {
        val r = currentRotation()
        if (r == displayRotation.value) return
        displayRotation.value = r
        Log.i(TAG, "rotation=$r landscape=${isLandscape()}")
        val v = view ?: return
        val params = when (mode) {
            IslandMode.EXPANDED -> expandedParams()
            IslandMode.COLLAPSED -> collapsedParams()
            IslandMode.HIDDEN -> return
        }
        runCatching { wm.updateViewLayout(v, params) }
    }

    override fun onDestroy() {
        mediaWatcher?.stop()
        torchWatcher?.stop()
        chargeWatcher?.stop()
        lowBatteryWatcher?.stop()
        callWatcher?.stop()
        runCatching { Shizuku.removeBinderReceivedListener(shizukuListener) }
        getSystemService(DisplayManager::class.java)
            ?.unregisterDisplayListener(displayListener)
        IslandBus.sink = null
        IslandBus.timerSink = null
        IslandBus.callSink = null
        stopTicking()
        unregisterReceiver(unlockReceiver)
        removeWindow()
        super.onDestroy()
    }

    // ---- state machine -------------------------------------------------

    /**
     * Collapsed priority: a transient notification interrupts anything; then the
     * timer (dominant over music, as specified); then the torch; then media.
     *
     * The torch sits above media because a light left burning costs battery and
     * is easy to forget, while a music glyph you can't see changes nothing.
     */
    private fun collapsedTrack(): Track? = when {
        // A live call beats everything. Nothing on the phone matters more than
        // the conversation you are currently in.
        call.value != null -> Track.CALL
        charge.value != null -> Track.CHARGE
        // Below CHARGE deliberately. The watcher already goes quiet while the
        // cable is in, so the two can't both be live — this only makes it explicit
        // that a battery filling up outranks one that was empty a moment ago.
        lowBattery.value != null -> Track.LOW_BATTERY
        current.value != null -> Track.NOTIF
        timer.value != null -> Track.TIMER
        torch.value != null -> Track.TORCH
        media.value != null -> Track.MEDIA
        else -> null
    }

    /** Ongoing tracks are the pages of the expanded pager, in priority order. */
    private fun ongoingTracks(): List<Track> = buildList {
        if (timer.value != null) add(Track.TIMER)
        if (torch.value != null) add(Track.TORCH)
        if (media.value != null) add(Track.MEDIA)
    }

    private fun enqueue(n: IslandNotif) {
        // While a call is connected, the calling app's own ongoing notification
        // IS the call, not news about it. Telegram posts a plain foreground
        // service notification once answered, and without this the island peeks
        // it on top of the very call pill it belongs to.
        if (inCallAudio && n.pkg == lastCaller?.pkg) return
        if (current.value?.key == n.key && mode != IslandMode.HIDDEN) {
            current.value = n
            return
        }
        queue.removeAll { it.key == n.key }
        queue.addLast(n)
        if (mode != IslandMode.EXPANDED) showNext()
    }

    private fun showNext() {
        if (gated() || queue.isEmpty()) return
        current.value = queue.removeFirst()
        // The one transition that used to log nothing, which made the whole
        // notification track look dead to qa/regress.sh when it was working.
        Log.i(TAG, "showNext(NOTIF) from mode=$mode, ${queue.size} queued")
        // Auto-expand: a 4s pill was unreadable and required winning a race to
        // tap it. Show the message outright, then hand back to the timer.
        mode = IslandMode.EXPANDED
        uiMode.value = mode
        uiTrack.value = Track.NOTIF
        addWindow(expandedParams())
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, peekMs())
    }

    /**
     * The cable went in. Peek a full-width pill, then hand straight back —
     * collapse() clears the transient and falls to whatever track is ongoing.
     *
     * The pill does not hide the clock or battery: the status bar draws above
     * overlays, and blanking it needs a signature permission. Instead the pill
     * spans the strip with its own content CENTRED, leaving the ends free, so
     * the system icons land inside the lozenge and it reads as one object.
     */
    private fun showCharging(info: ChargeInfo) {
        if (gated()) return
        Log.i(TAG, "showCharging(${info.percent}%)")
        charge.value = info
        mode = IslandMode.COLLAPSED
        uiMode.value = mode
        uiTrack.value = Track.CHARGE
        addWindow(chargeParams())
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, peekMs())
    }

    /**
     * The battery crossed a threshold on its way down. A peek, exactly like
     * [showCharging]: it says its piece and gets out of the way.
     */
    private fun showLowBattery(info: LowBatteryInfo) {
        if (gated()) return
        Log.i(TAG, "showLowBattery(${info.percent}%)")
        lowBattery.value = info
        mode = IslandMode.COLLAPSED
        uiMode.value = mode
        uiTrack.value = Track.LOW_BATTERY
        addWindow(chargeParams())
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, peekMs())
    }

    /** A ringing call is the one collapsed track that must open as a card. */
    private fun isRinging() = call.value?.incoming == true && call.value?.actionable == true

    /**
     * Ringing: show Answer/Decline outright and DON'T arm the retract timer. A
     * peek times out because a message can wait; a ringing phone cannot, and the
     * card has to still be there when the user looks down at it.
     */
    private fun showIncomingCall() {
        Log.i(TAG, "showIncomingCall(${call.value?.pkg})")
        mode = IslandMode.EXPANDED
        uiMode.value = mode
        uiTrack.value = Track.CALL
        handler.removeCallbacks(retract)
        addWindow(expandedParams())
    }

    private fun showCollapsed(track: Track) {
        if (track == Track.CALL && isRinging()) { showIncomingCall(); return }
        Log.i(TAG, "showCollapsed($track) from mode=$mode")
        mode = IslandMode.COLLAPSED
        uiMode.value = mode
        uiTrack.value = track
        // reconcile() can route here too, so the wide geometry lives with the
        // track rather than only on the showCharging() path.
        //
        // CALL deliberately does NOT share it. A wide pill has to centre its
        // content to keep the ends free for the system clock and battery, and
        // centred content sits directly under the camera lens. The charge pill
        // survives that because it is a two-second transient; a call pill is on
        // screen for the whole call, so it takes the narrow geometry and lets its
        // content straddle the cutout instead.
        // LOW_BATTERY shares the wide window for the opposite reason to CHARGE: its
        // pill is content-sized, and the wide window is simply what gives that
        // content room to be as long as it needs without clipping.
        val wide = track == Track.CHARGE || track == Track.LOW_BATTERY
        addWindow(if (wide) chargeParams() else collapsedParams())
        startTickingIfNeeded()
    }

    private fun expand() {
        if (mode != IslandMode.COLLAPSED) return
        Log.i(TAG, "expand() track=${uiTrack.value}")
        mode = IslandMode.EXPANDED
        uiMode.value = mode
        initialPage.value = ongoingTracks().indexOf(uiTrack.value).coerceAtLeast(0)
        addWindow(expandedParams())
        startTickingIfNeeded()
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, EXPAND_MS)
    }

    /**
     * Leaving the expanded view returns to the countdown rather than vanishing —
     * that is "when I go back to my apps it goes back to the countdown".
     */
    private fun collapse() {
        handler.removeCallbacks(retract)
        current.value = null
        charge.value = null
        lowBattery.value = null
        val track = collapsedTrack()
        if (track == null) { hide(); return }
        showCollapsed(track)
    }

    private fun hide() {
        Log.i(TAG, "hide(), mode=$mode")
        handler.removeCallbacks(retract)
        charge.value = null
        lowBattery.value = null
        stopTicking()
        removeWindow()
        mode = IslandMode.HIDDEN
        uiMode.value = mode
        current.value = null
        if (queue.isNotEmpty()) handler.postDelayed({ showNext() }, 350) else reconcile()
    }

    /** Called whenever a track appears or disappears. */
    private fun reconcile() {
        if (gated()) return
        val track = collapsedTrack()
        when {
            track == null && mode != IslandMode.HIDDEN -> hide()
            track == null -> Unit
            mode == IslandMode.HIDDEN -> showCollapsed(track)
            // A ringing call owns the expanded card until it is answered or gone.
            // Without this the next clause hides it, because CALL is deliberately
            // not one of ongoingTracks() — it is never a page of the pager.
            track == Track.CALL && isRinging() ->
                if (mode != IslandMode.EXPANDED) showIncomingCall() else Unit
            // Answered: the card has served its purpose, hand over to the pill.
            track == Track.CALL && mode == IslandMode.EXPANDED -> showCollapsed(track)
            // Ongoing track vanished while expanded — fall back or close
            mode == IslandMode.EXPANDED && ongoingTracks().isEmpty() -> hide()
            mode == IslandMode.COLLAPSED && uiTrack.value != track -> showCollapsed(track)
            else -> startTickingIfNeeded()
        }
    }

    // A visible countdown needs a 1s repaint; nothing ticks while hidden.
    private val ticker = object : Runnable {
        override fun run() {
            tick.value = System.currentTimeMillis()
            // Expired stays onscreen so it can be stopped from the island
            handler.postDelayed(this, 1000)
        }
    }
    private var ticking = false

    /** A countdown or a call duration — either needs a 1s repaint to stay honest. */
    private fun needsTicking() = timer.value != null || call.value != null

    private fun startTickingIfNeeded() {
        if (ticking || !needsTicking() || mode == IslandMode.HIDDEN) return
        ticking = true
        handler.post(ticker)
    }

    private fun stopTicking() {
        handler.removeCallbacks(ticker)
        ticking = false
    }

    /** QA hook: `adb shell settings put global island_peek_ms 15000` */
    private fun peekMs(): Long =
        android.provider.Settings.Global.getString(contentResolver, "island_peek_ms")
            ?.toLongOrNull() ?: PEEK_MS

    /** Screen off / locked: hold the queue, flush on unlock. */
    private fun gated(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        return !pm.isInteractive || km.isKeyguardLocked
    }

    // ---- window management ---------------------------------------------

    private fun addWindow(params: WindowManager.LayoutParams) {
        removeWindow()
        val o = OverlayOwner()
        val root = TapCatcher(
            context = this,
            onTap = {
                when {
                    // Ringing: Compose owns Answer and Decline, so the catcher
                    // must keep its hands off — otherwise a tap aimed at a button
                    // opens the dialer instead of pressing it.
                    isRinging() -> Unit
                    // A CONNECTED call has no expanded form — there is nothing the
                    // island should offer that the real call screen doesn't do
                    // better. Tapping goes there instead.
                    call.value != null -> launch(call.value?.contentIntent)
                    mode == IslandMode.COLLAPSED -> expand()
                }
            },
            // Swipe up on the collapsed pill means the same as swipe up on the
            // card: send it away. A transient peek goes entirely; an ongoing
            // track only steps back to the pill it came from.
            //
            // A live call is exempt: it is still happening, and reconcile() would
            // only put it straight back — a gesture that visibly does nothing is
            // worse than one that is ignored.
            onSwipeUp = {
                when {
                    call.value != null -> Unit
                    current.value != null -> hide()
                    else -> collapse()
                }
            },
        )
        // Owners must live on the ROOT view: Compose walks up the tree to find
        // them, so setting them on the inner ComposeView alone crashes.
        root.setViewTreeLifecycleOwner(o)
        root.setViewTreeSavedStateRegistryOwner(o)
        root.setViewTreeViewModelStoreOwner(o)
        val v = ComposeView(this).apply {
            setOnApplyWindowInsetsListener { _, insets ->
                val dc = insets.displayCutout
                cutout.value = dc?.boundingRectTop
                val top = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                if (top > 0) statusBarPx.value = top
                if (top == 0) {
                    // Immersive/fullscreen app. Keep the seeded resource height —
                    // collapsing to 0 would make the pill unhittable.
                    Log.i(TAG, "status bar inset 0 (immersive) — keeping seeded height")
                }
                insets
            }
            setContent {
                IslandContent(
                    notif = current,
                    mode = uiMode,
                    track = uiTrack,
                    timer = timer,
                    tick = tick,
                    tracks = ongoingTracks(),
                    initialPage = initialPage.value,
                    onTimerAction = { a -> runCatching { a.actionIntent.send() } },
                    cutout = cutout,
                    statusBarPx = statusBarPx,
                    media = media,
                    torch = torch,
                    charge = charge,
                    lowBattery = lowBattery,
                    call = call,
                    rotation = displayRotation,
                    onTorchLevel = { lvl -> torchWatcher?.setLevel(lvl) },
                    onTorchOff = { torchWatcher?.turnOff() },
                    onTapPill = {
                        if (call.value != null) launch(call.value?.contentIntent) else expand()
                    },
                    // Fire the call app's OWN intents. The island never answers a
                    // call itself, the same way it never owns a timer.
                    onAnswer = {
                        Log.i(TAG, "call: answer ${call.value?.pkg}")
                        launch(call.value?.answer)
                    },
                    onDecline = {
                        Log.i(TAG, "call: decline ${call.value?.pkg}")
                        launch(call.value?.decline)
                    },
                    onCollapse = { collapse() },
                    onDismiss = { hide() },
                    onOpen = { openNotification() },
                    onReplyFocus = { onReplyFocus() },
                )
            }
        }
        root.onBack = { if (mode == IslandMode.EXPANDED) collapse() else hide() }
        root.addView(v)
        root.interceptTaps =
            mode == IslandMode.COLLAPSED
        wm.addView(root, params)
        view = root
        owner = o
    }

    private fun removeWindow() {
        view?.let { runCatching { wm.removeView(it) } }
        owner?.destroy()
        view = null
        owner = null
    }

    private fun baseParams() = WindowManager.LayoutParams().apply {
        type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        format = PixelFormat.TRANSLUCENT
        // Follow the lens: it is on the left edge at ROTATION_90 and the right
        // edge at ROTATION_270, and centred along that edge either way.
        gravity = when (displayRotation.value) {
            Surface.ROTATION_90 -> Gravity.LEFT or Gravity.CENTER_VERTICAL
            Surface.ROTATION_270 -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
            else -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        y = 0
        // No FLAG_WATCH_OUTSIDE_TOUCH: it turned every stray tap anywhere on the
        // screen into a dismiss, so a peek was usually gone before it could be
        // read. Leaving is now an explicit act — swipe up, Back, or the timeout.
        //
        // ALT_FOCUSABLE_IM on top of NOT_FOCUSABLE so the IME never treats this
        // window as a target. Losing the keyboard in the app underneath was the
        // single most disruptive thing the island did.
        flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * Draw thin, listen tall. The visible pill is only status-bar height so it
     * reads as a lozenge hugging the camera; the window extends [TAP_LIP_DP]
     * below it with a transparent strip, because the status bar window sits
     * above overlays in z-order and eats every touch inside its own strip.
     */
    private fun windowHeightPx() = statusBarPx.value + dp(TAP_LIP_DP)

    /**
     * Fire the notification's own contentIntent — the thing that opens the app
     * at the message you tapped.
     *
     * A bare `send()` does nothing here: this is a background service, and
     * Android blocks background activity launches. Foreground-service status is
     * not an exemption. The launch has to opt in explicitly, exactly as SystemUI
     * does (its own sends carry `pendingIntent.backgroundActivityAllowed`).
     *
     * The island is only dismissed once the send actually succeeds, so a
     * rejected launch doesn't silently eat the notification too — which is how
     * this failed before: no app, no island, no error.
     */
    private fun openNotification() {
        if (launch(current.value?.contentIntent, current.value?.pkg)) hide()
    }

    /**
     * Fire a notification's PendingIntent, returning whether it actually went.
     * Shared by the notification card and the call pill so the awkward part —
     * the background-activity-launch opt-in described above — exists once.
     */
    private fun launch(pi: PendingIntent?, pkg: String? = null): Boolean {
        if (pi == null) { Log.w(TAG, "open: no contentIntent"); return false }
        val opts = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            )
        val sent = runCatching {
            pi.send(this, 0, null, null, null, null, opts.toBundle())
        }
        sent.onFailure { e ->
            // Cancelled between render and tap: the notification is already gone
            Log.w(TAG, "open: send failed (${e.javaClass.simpleName})")
        }
        if (sent.isSuccess) Log.i(TAG, "open: launched ${pkg ?: pi.creatorPackage}")
        return sent.isSuccess
    }

    /**
     * Length of the lozenge along the camera edge.
     *
     * Was capped at 130dp to limit the overlap with status-bar notification
     * icons. qa/declutter.sh removes those icons entirely, so the whole strip is
     * free and the pill can be sized for looks alone: wide enough that the
     * cutout sits inside a lozenge instead of hugging its edges.
     */
    private fun pillLengthPx() = dp(190)

    private fun collapsedParams() = baseParams().apply {
        // Window must equal the drawn pill exactly — slack becomes an invisible
        // touch trap that swallows taps and does nothing. In landscape that
        // means swapping BOTH axes, not just the gravity.
        if (isLandscape()) {
            width = windowHeightPx()
            height = pillLengthPx()
        } else {
            width = pillLengthPx()
            height = windowHeightPx()
        }
    }

    /** Spans the strip end to end — the clock and icons are off, so it can. */
    private fun chargeParams() = baseParams().apply {
        width = resources.displayMetrics.widthPixels
        height = windowHeightPx()
    }

    private fun expandedParams() = baseParams().apply {
        // Portrait: nearly the full short edge. Landscape: the same span would
        // be the whole long edge, a letterbox across the screen — cap it so the
        // card stays a card, anchored to the camera side.
        width = if (isLandscape()) {
            minOf(resources.displayMetrics.widthPixels - dp(16), dp(420))
        } else {
            resources.displayMetrics.widthPixels - dp(16)
        }
        height = WindowManager.LayoutParams.WRAP_CONTENT
        // Deliberately NOT focusable, even when the notification carries a reply
        // action. WhatsApp and Telegram always attach a RemoteInput, so keying
        // focus off replyAction meant the overlay stole focus the instant it
        // appeared and killed the keyboard in the app being typed in. Focus is
        // taken later, by setFocusable(true), and only once the reply field is
        // actually tapped.
    }

    /**
     * Hand focus to the island, or give it back.
     *
     * A window cannot receive text input without focus, but a focused overlay
     * tears down the IME of whatever is underneath — so focus is a thing to
     * borrow for the duration of a reply, not a property of the window.
     *
     * Rebuilt from [expandedParams] rather than mutating the live params, so the
     * geometry stays in one place.
     */
    private fun setFocusable(on: Boolean) {
        val v = view ?: return
        val p = expandedParams()
        if (on) {
            p.flags = p.flags and
                (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM).inv()
        }
        Log.i(TAG, "setFocusable($on)")
        runCatching { wm.updateViewLayout(v, p) }
    }

    /**
     * The reply field was tapped. Take focus so the keyboard can open, and stop
     * the peek timing out from under someone mid-sentence — but re-arm a longer
     * one, because a focusable overlay left open swallows every keystroke on the
     * device and there has to be a way out that isn't a reboot.
     */
    private fun onReplyFocus() {
        setFocusable(true)
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, REPLY_MS)
    }

    // ---- foreground plumbing -------------------------------------------

    private fun foregroundNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Island service", NotificationManager.IMPORTANCE_MIN)
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Island running")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
    }

    companion object {
        private const val TAG = "IslandService"
        private const val CHANNEL = "island_fg"
        private const val FG_ID = 1
        private const val TAP_LIP_DP = 34
        private const val PEEK_MS = 4_000L
        private const val EXPAND_MS = 15_000L
        /** Long, but not infinite: a focused overlay eats every keystroke. */
        private const val REPLY_MS = 30_000L
    }
}
