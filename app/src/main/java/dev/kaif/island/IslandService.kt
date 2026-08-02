package dev.kaif.island

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** How the island is shown. WHAT it shows is decided by track priority. */
enum class IslandMode { HIDDEN, COLLAPSED, EXPANDED }

/** Which track owns the collapsed pill. Timer outranks media by design. */
enum class Track { NOTIF, TIMER, MEDIA }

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
    private val tick = mutableStateOf(0L)
    private val initialPage = mutableStateOf(0)
    private val cutout = mutableStateOf<Rect?>(null)
    // Seeded from resources: insets only arrive after the first window is added,
    // so without this the very first pill would size itself from zero.
    private val statusBarPx by lazy {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        mutableStateOf(if (id > 0) resources.getDimensionPixelSize(id) else dp(24))
    }
    private val media = mutableStateOf<MediaInfo?>(null)
    private var mediaWatcher: MediaWatcher? = null

    // Expanded times out to the pill, not to nothing, while a track is ongoing
    private val retract = Runnable { collapse() }

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (mode == IslandMode.HIDDEN) showNext() else reconcile()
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
                if (timer.value == null) stopTicking()
                reconcile()
            }
        }
        mediaWatcher = MediaWatcher(this) { info ->
            handler.post { media.value = info; reconcile() }
        }.also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        mediaWatcher?.stop()
        IslandBus.sink = null
        IslandBus.timerSink = null
        stopTicking()
        unregisterReceiver(unlockReceiver)
        removeWindow()
        super.onDestroy()
    }

    // ---- state machine -------------------------------------------------

    /**
     * Collapsed priority: a transient notification interrupts anything; then the
     * timer (dominant over music, as specified); then media.
     */
    private fun collapsedTrack(): Track? = when {
        current.value != null -> Track.NOTIF
        timer.value != null -> Track.TIMER
        media.value != null -> Track.MEDIA
        else -> null
    }

    /** Ongoing tracks are the pages of the expanded pager, in priority order. */
    private fun ongoingTracks(): List<Track> = buildList {
        if (timer.value != null) add(Track.TIMER)
        if (media.value != null) add(Track.MEDIA)
    }

    private fun enqueue(n: IslandNotif) {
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
        // Auto-expand: a 4s pill was unreadable and required winning a race to
        // tap it. Show the message outright, then hand back to the timer.
        mode = IslandMode.EXPANDED
        uiMode.value = mode
        uiTrack.value = Track.NOTIF
        addWindow(expandedParams())
        handler.removeCallbacks(retract)
        handler.postDelayed(retract, peekMs())
    }

    private fun showCollapsed(track: Track) {
        Log.i(TAG, "showCollapsed($track) from mode=$mode")
        mode = IslandMode.COLLAPSED
        uiMode.value = mode
        uiTrack.value = track
        addWindow(collapsedParams())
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
        val track = collapsedTrack()
        if (track == null) { hide(); return }
        showCollapsed(track)
    }

    private fun hide() {
        Log.i(TAG, "hide(), mode=$mode")
        handler.removeCallbacks(retract)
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

    private fun startTickingIfNeeded() {
        if (ticking || timer.value == null || mode == IslandMode.HIDDEN) return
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
        val root = TapCatcher(this) {
            if (mode == IslandMode.COLLAPSED) expand()
        }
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
                    onTapPill = { expand() },
                    onCollapse = { collapse() },
                    onDismiss = { hide() },
                    onOpen = { current.value?.contentIntent?.send(); hide() },
                )
            }
        }
        root.onBack = { if (mode == IslandMode.EXPANDED) collapse() else hide() }
        root.addView(v)
        root.interceptTaps =
            mode == IslandMode.COLLAPSED
        root.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_OUTSIDE -> {
                    when {
                        mode == IslandMode.EXPANDED -> collapse()
                        // Ongoing tracks rest here; only a transient peek dismisses
                        current.value != null -> hide()
                        else -> Unit
                    }
                    true
                }
                else -> false
            }
        }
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
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = 0
        flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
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

    private fun collapsedParams() = baseParams().apply {
        // 130dp against a ~75dp height gives a lozenge rather than a squircle.
        // Slightly wider than the icon-free gap (~105dp); that overlap is the
        // cost of the shape reading as a pill.
        width = dp(130)
        // Window must equal the drawn pill exactly — slack becomes an invisible
        // touch trap that swallows taps and does nothing
        height = windowHeightPx()
    }

    private fun expandedParams() = baseParams().apply {
        width = resources.displayMetrics.widthPixels - dp(16)
        height = WindowManager.LayoutParams.WRAP_CONTENT
        // Only grab focus when there is a reply field to type into. A focusable
        // window stops getting ACTION_OUTSIDE, which is what made the expanded
        // timer impossible to minimise.
        if (current.value?.replyAction != null) {
            flags = flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        }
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
    }
}
