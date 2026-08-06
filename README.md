# pixel-island

A Dynamic Island for Android that is *invisible when idle*. No permanent
overlay: a black lozenge grows out of the camera cutout when something is
happening, and retracts to nothing when it isn't.

Built and tested on a Pixel 7 Pro (Android 17). Personal, sideloaded — see
[Caveats](#caveats) before installing.

**What it shows**, in priority order:

| Track | Behaviour |
|---|---|
| Call | Live call duration, counting up. Outranks everything. Tap to open the call screen. |
| Charging | The cable went in, and the level it went in at. A peek, not an ongoing track. |
| Low battery | Fires once on the way down through 20%, again through 10%. Silent while plugged in, and rearmed once the level climbs back above 20%. A peek, like charging. |
| Notification | Auto-expands so it can be read, then hands back. Inline reply supported. |
| Timer | Live countdown mirrored from the Clock app. Dominant over music. |
| Music | Source app's icon + play state; expand for transport controls. |

Timer and music coexist: expand and swipe horizontally between them. Leaving
the expanded view returns to the countdown.

## Modules
- `app/` — the island. Foreground service + notification listener + overlay.
- `cannon/` — QA stub that posts every notification shape, including
  `RemoteInput` (which `adb shell cmd notification post` can't produce).
- `stubs/` — compile-only shims for `@SystemApi` classes (see below).
- `qa/` — emulator rig and test scripts.

## Setup
```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
qa/grant.sh                 # overlay + notification-listener grants over adb
qa/make-permanent.sh        # island replaces system heads-up banners
qa/declutter.sh             # hide status-bar notification icons (see below)
```
Or launch the app and grant the two permissions by hand.

## The timer
Mirrors the Clock app rather than owning a timer, so "Hey Google, set a timer
for 10 minutes" works and the island can never disagree with the real one.
Pause / Add 1 min / Stop fire Clock's own notification actions.

**Clock 9.0 changed the format entirely.** The "Timers v2" channel posts an
Android 16 promoted-ongoing `Notification$MetricStyle`: no `sortKey` at all,
`contentView=null`, `title`/`text` null. Both older paths below read exactly
those fields, so on an updated phone the timer silently stopped reaching the
island — no error, no log, just nothing. The countdown now lives in the
`android.metrics` extra, a list of bundles each carrying:

```
metrics[0].label                     = Timer
metrics[0].value.zeroElapsedRealtime = 15434384   # elapsedRealtime at zero
metrics[0].value.countDown           = true
```

That is strictly better than what it replaced — an absolute zero point needing
no parsing and no anchoring against `notification.when`. Clock posts one entry
per running timer; the island shows the one firing soonest. The two older paths
remain as fallbacks, and cannot collide: a phone with Clock 9 has no `sortKey`,
and a phone with older Clock has no `metrics`.

Google Clock makes this harder than it looks: its timer notification has
`title=null`, `text=null`, no chronometer extras, and a custom RemoteViews
layout. The countdown is only readable from an undocumented debug string it
puts in `sortKey`:

```
1 8|↺354|RUNNING|▶16:22:27.400|Σ0:02:30|Δ0:00:03|⏳0:02:27
```

`⏳` is the remaining time *at post time*, anchored by `notification.when`, so
the island counts down locally without the app re-posting. That parsing is
Clock-specific and could break on an update, so there is a generic fallback
that reads a counting-down `Chronometer` out of the notification's RemoteViews.

## Calls
Mirrored from the call notification, never owned — the same discipline as the
timer, and it means cellular, WhatsApp, Telegram and Signal all work with no code
per app and no telephony permissions.

**Connected calls only.** A ringing call is deliberately ignored, and not just on
the call track: a `CATEGORY_CALL` notification that yields no `CallInfo` returns
early rather than falling through to the notification queue. Without that it
peeked as an ordinary notification card next to the dialer's own full-screen
ringing UI — duplicate noise, and a fight the island cannot win anyway, because a
full-screen intent draws above every app overlay.

Connected vs ringing comes from `android.callType` (`Notification.CallStyle`,
API 31+): `1` incoming, `2` ongoing, `3` screening. Apps that don't use
`CallStyle` have no such extra, so a `fullScreenIntent` stands in for it — that is
what a ringing call has and a connected one doesn't. `notification.when` is the
connect time on an ongoing `CallStyle`, which is exactly the anchor the count-up
needs.

The pill shows the app icon and the duration, and **not the caller's name**. The
name only fits by centring the content or spanning the strip, and either way the
camera lens punches a hole through it for the whole call. The middle of the pill
belongs to the camera. The name is one tap away.

There is no expanded card: anything the island could offer mid-call, the real call
screen does better, so tapping goes there. Swipe-up is ignored while a call is
live — `reconcile()` would only put it straight back, and a gesture that visibly
does nothing is worse than one that is ignored.

## Replacing the system notification
`qa/make-permanent.sh` sets `heads_up_notifications_enabled 0`, making the
island the only popup. Notifications still land in the shade — nothing is
cancelled, so a missed peek is never a lost message.

Why not the "proper" API: `NotificationAssistantService.onNotificationEnqueued()`
can demote importance to suppress a banner, but Android reserves the assistant
slot for system apps. `cmd notification allow_assistant` silently refuses a
sideloaded package (verified on Android 17 — the approved assistant stays
Google's AiAi and the service never binds). `stubs/` and `IslandAssistant.kt`
remain in the tree in case that ever opens up.

This also fixes tap-over-apps: system heads-up banners draw *above*
`TYPE_APPLICATION_OVERLAY`, so while they existed they stole both the pixels
and the touch whenever an app was foreground.

## Caveats
- **`QUERY_ALL_PACKAGES`** is required to resolve app icons for apps that
  aren't installed yet. It is Play-restricted; this app is sideloaded.
- **`heads_up_notifications_enabled 0` is global**, affecting every app.
  Revert with `adb shell settings put global heads_up_notifications_enabled 1`.
- **`qa/declutter.sh` is global and does not survive a reboot.** Status bar
  disable flags are held against a binder token, not persisted, so the
  notification icons are back on **every** boot — and can be lost at any other
  time too: observed on device with no reboot at all, `mDisabled1` simply dropped
  `0x20000` and the icons returned with no error. Nothing on the phone can
  re-apply it; `STATUS_BAR` is signature-level and `pm grant` only handles runtime
  permissions, so this is permanently a tethered-only fix. The script now reads
  `mDisabled1` back and fails loudly instead of assuming. `qa/declutter-watch.sh`
  re-applies on every reconnect, which makes a reboot-while-plugged-in
  self-healing; a reboot away from the PC is not. Revert deliberately with
  `adb shell cmd statusbar send-disable-flag none`.
- With notification icons hidden, a **missed island peek leaves no at-a-glance
  cue** — nothing in the strip hints something is waiting until you pull the
  shade. Nothing is lost; only the persistent hint is.
- Sensitive Settings screens suppress all app overlays (tapjacking
  protection), so the island won't appear there. That is the OS working.

## Hard-won findings
- The status bar window sits **above** app overlays in z-order and eats every
  touch in its strip. The pill must hang a lip below it; that lip is the only
  tappable part. (Same reason iOS's island hangs below the notch.) The visible
  shape is drawn thin while the window stays taller — draw thin, listen tall.
- **`ComposeView` is a `ViewGroup`**, so its child consumes touches and an
  `OnTouchListener` on it never runs. Tap-to-expand rode on Compose's
  `clickable`, which doesn't exist until first composition — an intermittent
  dead tap. `TapCatcher` intercepts DOWN above Compose in collapsed states;
  ViewTree owners must be set on that **root** view or Compose crashes.
- A window must be focusable for inline reply, but a focusable window stops
  receiving `ACTION_OUTSIDE`, and predictive back means the BACK key may never
  arrive — which left the expanded card with no way to dismiss. It now only
  takes focus when there is actually a reply field.
- App icons need `QUERY_ALL_PACKAGES`; package visibility filtering makes
  `getApplicationIcon()` throw for every other app.
- `MediaSessionManager.getActiveSessions()` returns sessions in **priority**
  order, not playback order — `firstOrNull()` latches whatever is on top, so
  music only appeared while its app was foreground. Selecting on `STATE_PLAYING`
  fixes that but overshoots: the island then vanishes the moment you pause,
  deleting the very transport controls you just used. Neither "any session" nor
  "playing right now" is the question — it is **"have I heard this session
  play"**. Track the sessions seen playing; keep the newest one while it is
  merely `PAUSED`; drop it on `STOPPED`/`NONE` or when the session dies, which
  is what swiping the app away actually produces.
- Status-bar **notification icons are not `icon_blacklist` slots**.
  `Settings.Secure.icon_blacklist` only covers the slots `cmd statusbar
  get-status-icons` prints (`wifi`, `bluetooth`, `alarm_clock`, `volume`…); the
  notification icon area is a separate view. The only reach into it is
  `DISABLE_NOTIFICATION_ICONS`, and `android.permission.STATUS_BAR` is
  signature-level — `pm grant` handles runtime permissions only, so a sideloaded
  app can never call `StatusBarManager.disable()` itself. Hence an adb script,
  not app code. A launcher is no substitute: the status bar belongs to SystemUI,
  so a launcher can only hide it on its own window, never system-wide.
- A `NotificationListenerService` only sees notifications posted **after** it
  connects, and it binds before the service that consumes them. Replay
  `activeNotifications` on connect *and* replay the last value when a sink
  attaches, or a timer running through a reboot is invisible.
- **A focusable overlay destroys the keyboard underneath it.** Focus was taken at
  window-add time whenever a notification carried a `RemoteInput` — and WhatsApp
  and Telegram always do — so a message arriving while you were typing tore down
  the IME mid-sentence. Focus is needed only while a reply is actually being
  typed, so it is now borrowed on tap and the window is otherwise
  `NOT_FOCUSABLE or ALT_FOCUSABLE_IM`. The consequence is that a reply field
  cannot be a plain `OutlinedTextField`: it can never receive focus in a
  non-focusable window, so the tap that *buys* the focus has to come first. Hence
  a stub that swaps itself for the real field.
- **`FLAG_WATCH_OUTSIDE_TOUCH` is not a dismiss gesture.** It made every stray tap
  anywhere on the screen cancel the peek, so notifications routinely vanished
  before they could be read. Dismissal is a deliberate swipe up now, and the flag
  is gone. Back still works, and a window without it also stops fighting the
  focus rules that used to break the expanded timer.
- Notifications from `android`/SystemUI (ANR dialogs, ranker groups) must be
  filtered or every system hiccup becomes an island.

## QA
```bash
qa/regress.sh               # ALL tracks, on a real device — run before committing
qa/qa-up.sh                 # headless AVD (--gui for a window)
qa/notif-uat.sh             # notification matrix across 7 foreground apps
qa/notif-matrix.sh          # shell-postable notification shapes
qa/cutout-flip.sh           # prove pill geometry follows any cutout
qa/qa-down.sh
```
`adb shell settings put global island_peek_ms 20000` slows the peek for
scripted taps (`settings delete` restores the 4s default).

**Run `qa/regress.sh` on the phone, not the emulator, and run it for every
change rather than only the track being worked on.** Both halves of that were
learned the hard way: a release added torch, charging, landscape and a launcher
on top of a working timer and verified only that it compiled — and the emulator
would not have caught the break anyway, because its Clock is old enough to still
post `sortKey`. Compiling is not passing, and passing on an emulator is not
passing.

Emulator QA covers correctness; feel — springs, shaders, timing — only means
anything on real hardware. The bundled `qa/docker-compose.yml` is kept for
reference but its emulator wedges on Linux 6.18; the host SDK emulator
replaces it.

## Not done yet
AGSL metaball morph, album art, Answer/Decline (the island stays out of ringing
by design — see [Calls](#calls)), multiple simultaneous timers (Clock 9 exposes
them all; the island shows the soonest). Timer-expiry "Stop" is implemented but
not yet verified live.

**Known bug: a missed Clock timer masks a running one.** Clock posts `Missed
timer` entries whose `zeroElapsedRealtime` is in the past, and `fromMetrics` takes
the soonest — which is always the missed one. Observed on device showing `0:00` in
red while Clock had nine minutes left; resetting the missed timers fixes it
instantly. The fix is to prefer the soonest *future* zero point and fall back to
an expired one only when all are expired.
