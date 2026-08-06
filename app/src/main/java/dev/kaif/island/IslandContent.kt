package dev.kaif.island

import android.app.RemoteInput
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.Surface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

/**
 * Quarter turns to apply to a pill's own glyphs. The lozenge is laid out
 * natively along the camera edge, so only its contents rotate — this is how
 * they reach the leaves without threading a parameter through every pill.
 */
internal val LocalPillTurns = compositionLocalOf { 0 }

private val PillShape = RoundedCornerShape(percent = 50)
private val CardShape = RoundedCornerShape(28.dp)
private val IslandBlack = Color(0xFF0A0A0A)
private val ChargeGreen = Color(0xFF30D158)

/**
 * The one place this system breaks from its accent, to carry a system-level
 * warning. Deliberately NOT [DeclineRed]: that one is a button tint, this is the
 * design's own #ef4444 and the two should not drift into each other.
 */
private val LowBatteryRed = Color(0xFFEF4444)
private val CallGreen = Color(0xFF4CD964)
private val DeclineRed = Color(0xFFFF6B6B)

/** Must match IslandService.TAP_LIP_DP so window and content are the same size. */
private val TapLipDp = 34.dp

/** Must match IslandService.pillLengthPx(): the lozenge's span along the camera edge. */
private val PillLengthDp = 190.dp

@Composable
fun IslandContent(
    notif: State<IslandNotif?>,
    mode: State<IslandMode>,
    track: State<Track>,
    timer: State<TimerInfo?>,
    tick: State<Long>,
    tracks: List<Track>,
    initialPage: Int,
    onTimerAction: (android.app.Notification.Action) -> Unit,
    cutout: State<Rect?>,
    statusBarPx: State<Int>,
    media: State<MediaInfo?>,
    torch: State<TorchInfo?>,
    charge: State<ChargeInfo?>,
    lowBattery: State<LowBatteryInfo?>,
    call: State<CallInfo?>,
    rotation: State<Int>,
    onTorchLevel: (Int) -> Unit,
    onTorchOff: () -> Unit,
    onTapPill: () -> Unit,
    onCollapse: () -> Unit,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onReplyFocus: () -> Unit,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
) {
    if (mode.value == IslandMode.HIDDEN) return

    // Which way to turn the pill so it lies along the camera's edge and its
    // contents still read upright for how the phone is being held.
    val quarterTurns = when (rotation.value) {
        Surface.ROTATION_90 -> 1
        Surface.ROTATION_270 -> -1
        else -> 0
    }

    Box(
        modifier = Modifier.fillMaxWidth().wrapContentSize(Alignment.TopCenter),
    ) {
        if (mode.value == IslandMode.COLLAPSED) {
            when (track.value) {
                Track.NOTIF -> notif.value?.let {
                    Pill(it, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.TIMER -> timer.value?.let {
                    TimerPill(it, tick.value, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.MEDIA -> media.value?.let {
                    MediaPill(it, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.TORCH -> torch.value?.let {
                    TorchPill(cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.CHARGE -> charge.value?.let {
                    ChargePill(it, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.LOW_BATTERY -> lowBattery.value?.let {
                    LowBatteryPill(it, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
                Track.CALL -> call.value?.let {
                    CallPill(it, tick.value, cutout.value, statusBarPx.value, quarterTurns, onTapPill)
                }
            }
        } else if (call.value?.incoming == true) {
            // Ringing outranks the pager and the notification card both. No swipe
            // wrapper: a ringing call is not something to flick away by accident.
            IncomingCallCard(call.value!!, onAnswer, onDecline)
        } else {
            ExpandedPager(
                onCollapse = onCollapse,
                notif = notif.value,
                initialPage = initialPage,
                timer = timer.value,
                media = media.value,
                torch = torch.value,
                onTorchLevel = onTorchLevel,
                onTorchOff = onTorchOff,
                tick = tick.value,
                tracks = tracks,
                onTimerAction = onTimerAction,
                onDismiss = onDismiss,
                onOpen = onOpen,
                onReplyFocus = onReplyFocus,
            )
        }
    }
}

/** Countdown mirrored from the clock app. Timer outranks music in the pill. */
@Composable
private fun TimerPill(
    t: TimerInfo,
    tick: Long,
    cutout: Rect?,
    statusBarPx: Int,
    quarterTurns: Int,
    onTap: () -> Unit,
) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap) {
        AppIcon(t.pkg, size = 20.dp)
        Text(
            text = if (t.expired) "0:00" else formatRemaining(t.remainingMs(nowOf(tick))),
            color = if (t.expired) Color(0xFFFF6B6B) else Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** Ties the rendered value to the 1s tick so recomposition actually happens. */
private fun nowOf(tick: Long): Long = if (tick > 0L) tick else System.currentTimeMillis()

private fun formatRemaining(ms: Long): String {
    val total = (ms + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/**
 * Expanded view. A transient notification shows its own card; otherwise the
 * ongoing tracks become swipeable pages, opening on the dominant one (timer).
 */
@Composable
private fun ExpandedPager(
    onCollapse: () -> Unit,
    notif: IslandNotif?,
    initialPage: Int,
    timer: TimerInfo?,
    media: MediaInfo?,
    torch: TorchInfo?,
    onTorchLevel: (Int) -> Unit,
    onTorchOff: () -> Unit,
    tick: Long,
    tracks: List<Track>,
    onTimerAction: (android.app.Notification.Action) -> Unit,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onReplyFocus: () -> Unit,
) {
    if (notif != null) {
        SwipeUpToDismiss(onDismiss) { ExpandedCard(notif, onDismiss, onOpen, onReplyFocus) }
        return
    }
    if (tracks.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, tracks.lastIndex),
        pageCount = { tracks.size },
    )
    // Ongoing tracks step back to their pill rather than vanishing, so "dismiss"
    // here means collapse. The gesture is identical either way, which is the
    // point: one motion, one meaning, whatever is on screen.
    SwipeUpToDismiss(onCollapse) {
        Column {
            HorizontalPager(state = pagerState) { page ->
                when (tracks[page]) {
                    Track.TIMER -> timer?.let { TimerCard(it, tick, onTimerAction, onCollapse) }
                    Track.MEDIA -> media?.let { MediaCard(it, onCollapse) }
                    Track.TORCH -> torch?.let { TorchCard(it, onTorchLevel, onTorchOff) }
                    // Transient: never a page of the pager
                    Track.CHARGE -> Unit
                    Track.LOW_BATTERY -> Unit
                    Track.NOTIF -> Unit
                    // The call track has no expanded form at all — tapping it
                    // opens the real call screen instead.
                    Track.CALL -> Unit
                }
            }
            if (tracks.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    repeat(tracks.size) { i ->
                        Box(
                            Modifier
                                .padding(horizontal = 3.dp)
                                .size(6.dp)
                                .background(
                                    if (i == pagerState.currentPage) Color.White else Color(0x55FFFFFF),
                                    CircleShape,
                                )
                        )
                    }
                }
            }
        }
    }
}

/**
 * Swipe up to send the island away, the way the stock heads-up banner goes.
 *
 * This replaces a bare `detectVerticalDragGestures { if (dy < -12f) … }`, which
 * fired on a twelve-pixel twitch with no animation — the card simply blinked out
 * of existence with no sense that a gesture had happened. Worse, dismissal used
 * to also ride on FLAG_WATCH_OUTSIDE_TOUCH, so any tap anywhere killed the peek
 * before it could be read. Leaving is now something you do on purpose.
 *
 * Downward drag is rubber-banded rather than blocked outright: a hard stop feels
 * broken, a quarter-rate give reads as "this doesn't go that way".
 */
@Composable
private fun SwipeUpToDismiss(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val offsetY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var heightPx by remember { mutableIntStateOf(0) }
    // Latch it: the drag continues to deliver events while the exit animation
    // runs, and firing onDismiss twice hides an island that is already gone.
    var dismissed by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .onSizeChanged { heightPx = it.height }
            .offset { IntOffset(0, offsetY.value.roundToInt()) }
            .graphicsLayer {
                val travel = if (heightPx > 0) (-offsetY.value / heightPx) else 0f
                alpha = 1f - travel.coerceIn(0f, 1f) * 0.8f
            }
            .pointerInput(heightPx) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dy ->
                        if (dismissed) return@detectVerticalDragGestures
                        change.consume()
                        val next = offsetY.value + if (dy < 0) dy else dy * 0.25f
                        scope.launch { offsetY.snapTo(next.coerceAtMost(RubberBandPx)) }
                    },
                    onDragEnd = {
                        if (dismissed) return@detectVerticalDragGestures
                        val threshold = heightPx * 0.25f
                        if (heightPx > 0 && -offsetY.value > threshold) {
                            dismissed = true
                            scope.launch {
                                offsetY.animateTo(
                                    -heightPx.toFloat(),
                                    spring(stiffness = Spring.StiffnessMedium),
                                )
                                onDismiss()
                            }
                        } else {
                            scope.launch {
                                offsetY.animateTo(
                                    0f,
                                    spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                )
                            }
                        }
                    },
                )
            },
    ) { content() }
}

/** How far the card will give when pulled the wrong way. */
private const val RubberBandPx = 24f

@Composable
private fun TimerCard(
    t: TimerInfo,
    tick: Long,
    onAction: (android.app.Notification.Action) -> Unit,
    onCollapse: () -> Unit,
) {
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .clickable(onClick = onCollapse)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (t.expired) "Time's up" else formatRemaining(t.remainingMs(nowOf(tick))),
            color = if (t.expired) Color(0xFFFF6B6B) else Color.White,
            style = MaterialTheme.typography.headlineMedium,
        )
        if (t.paused) {
            Text("Paused", color = Color(0xFFB0B0B0), style = MaterialTheme.typography.labelMedium)
        }
        // Clock's own actions (Stop / Pause / Add 1 min) — never reimplemented,
        // so the island and the real timer can never disagree.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            t.actions.forEach { a ->
                TextButton(onClick = { onAction(a) }) { Text(a.title.toString()) }
            }
        }
    }
}

@Composable
private fun Pill(n: IslandNotif, cutout: Rect?, statusBarPx: Int, quarterTurns: Int, onTap: () -> Unit) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap) {
        AppIcon(n.pkg, n.smallIcon, 20.dp)
    }
}

/**
 * Shared lozenge chrome. The black shape is only [visibleHeight] tall — status
 * bar height, so it hugs the camera — while the outer Box fills the taller
 * window and carries the click, giving a real tap target below the status bar
 * without a fat blob onscreen.
 *
 * Horizontally the content is pushed to the two ends, never centred: the cutout
 * is centred too, so centred content sits directly under the camera lens. The
 * middle of the pill belongs to the camera; the ends belong to the content.
 */
@Composable
private fun PillFrame(
    cutout: Rect?,
    statusBarPx: Int,
    quarterTurns: Int,
    onTap: () -> Unit,
    /**
     * Ends by default: narrow pills sit either side of the cutout. The charging
     * pill centres instead, because it spans the whole strip and the ends are
     * where the system clock and battery draw — content there would collide.
     */
    centred: Boolean = false,
    /**
     * Size the black shape to its content instead of the strip. The WINDOW is
     * still full width either way — this only decides how much of it the lozenge
     * paints, which is what makes a short alert read as its own object rather
     * than a bar across the phone.
     */
    wrapWidth: Boolean = false,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val statusBarH = with(density) { statusBarPx.toDp() }
    val cutoutH = cutout?.let { with(density) { it.height().toDp() } } ?: 0.dp
    val thickness = maxOf(statusBarH, cutoutH + 8.dp, 36.dp)
    val rotated = quarterTurns != 0

    Box(
        modifier = Modifier.fillMaxSize().clickable(onClick = onTap),
        // Portrait hangs off the top edge. Landscape hugs the camera's side
        // edge, so the lozenge is pinned to that side instead.
        contentAlignment = when (quarterTurns) {
            1 -> Alignment.CenterStart
            -1 -> Alignment.CenterEnd
            else -> Alignment.TopCenter
        },
    ) {
        if (rotated) {
            // Lay the lozenge out natively along the edge rather than rotating
            // an oversized horizontal one: a rotated box keeps its original
            // layout bounds, so the long axis overflowed the window and was
            // clipped to a stub. Only the CONTENTS turn, which is what makes
            // the icons read upright for how the phone is held.
            Column(
                modifier = Modifier
                    .height(PillLengthDp)
                    .width(thickness)
                    .background(IslandBlack, PillShape)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement =
                    if (centred) Arrangement.Center else Arrangement.SpaceBetween,
                // content() emits siblings. Wrapping them in a single Box made
                // them overlap instead of spacing out down the edge — the
                // children have to be the Column's own, not one Box's.
            ) {
                CompositionLocalProvider(LocalPillTurns provides quarterTurns) { content() }
            }
        } else {
            Row(
                modifier = Modifier
                    .then(if (wrapWidth) Modifier.wrapContentWidth() else Modifier.fillMaxWidth())
                    .height(thickness)
                    .background(IslandBlack, PillShape)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement =
                    if (centred) Arrangement.Center else Arrangement.SpaceBetween,
            ) { content() }
        }
    }
}

/**
 * The cable just went in. Spans the whole strip, but keeps its own content in
 * the middle: the status bar draws above overlays, so the real clock and battery
 * land on the empty ends and appear to sit INSIDE the lozenge.
 */
@Composable
private fun ChargePill(
    c: ChargeInfo,
    cutout: Rect?,
    statusBarPx: Int,
    quarterTurns: Int,
    onTap: () -> Unit,
) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap, centred = true) {
        Text(
            "Charging",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "${c.percent}%",
            color = ChargeGreen,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.width(8.dp))
        BatteryBar(c.percent)
    }
}

/**
 * The battery is running out.
 *
 * A narrow lozenge sized to its own content rather than the strip: unlike the
 * charging pill this is not trying to leave the ends free for the system clock and
 * battery, it is trying to read as one object. Two seconds of straddling the lens
 * is the price, and for a transient that is affordable — the same trade the charge
 * pill makes in the other direction.
 *
 * Red throughout on the glyph and the number, per the design: this is the one place
 * the island breaks from its accent, because a system-level warning should not look
 * like everything else. "Low Battery" itself stays white so the warning reads as
 * information rather than an error.
 */
@Composable
private fun LowBatteryPill(
    b: LowBatteryInfo,
    cutout: Rect?,
    statusBarPx: Int,
    quarterTurns: Int,
    onTap: () -> Unit,
) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap, centred = true, wrapWidth = true) {
        // Staggered, so the alert assembles rather than appearing all at once —
        // motion is what makes a 2s peek register as an event.
        StaggeredIn(120) {
            BatteryGlyph(b.percent, LowBatteryRed, pulsing = true)
        }
        Spacer(Modifier.width(6.dp))
        StaggeredIn(240) {
            Text(
                "${b.percent}%",
                color = LowBatteryRed,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.width(12.dp))
        StaggeredIn(320) {
            Box(
                modifier = Modifier
                    .size(width = 1.dp, height = 24.dp)
                    .background(Color(0x24FFFFFF)),
            )
        }
        Spacer(Modifier.width(12.dp))
        StaggeredIn(400) {
            Text(
                "Low Battery",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
        }
    }
}

/** Fade and rise, [delayMs] after the pill appears. The design's `di-in`. */
@Composable
private fun StaggeredIn(delayMs: Int, content: @Composable () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, delayMillis = delayMs),
        )
    }
    Box(
        modifier = Modifier.graphicsLayer {
            alpha = progress.value
            // 4px up, matching the mock. Scale is left out: at this size it reads
            // as a wobble rather than an entrance.
            translationY = (1f - progress.value) * 4.dp.toPx()
        },
    ) { content() }
}

/**
 * An outlined battery with a nub, tinted by the caller.
 *
 * Separate from [BatteryBar] on purpose. That one is a solid fill on a translucent
 * track, which reads as a meter — right for "charging, here's how far along". This
 * is the phone's own battery iconography, which is what a warning has to look like
 * to be recognised as one.
 */
@Composable
private fun BatteryGlyph(percent: Int, tint: Color, pulsing: Boolean = false) {
    val alpha = if (!pulsing) 1f else {
        val transition = rememberInfiniteTransition(label = "lowBatteryPulse")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
            label = "lowBatteryPulseAlpha",
        ).value
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.graphicsLayer { this.alpha = alpha },
    ) {
        Box(
            modifier = Modifier
                .size(width = 24.dp, height = 12.dp)
                .border(1.6.dp, tint, RoundedCornerShape(3.dp))
                .padding(1.5.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                    .background(tint, RoundedCornerShape(1.5.dp)),
            )
        }
        Spacer(Modifier.width(1.dp))
        Box(
            modifier = Modifier
                .size(width = 2.dp, height = 5.dp)
                .background(tint, RoundedCornerShape(topEnd = 1.5.dp, bottomEnd = 1.5.dp)),
        )
    }
}

/**
 * An incoming call: who, Answer, Decline.
 *
 * Both buttons fire the call app's own PendingIntents, so the island never
 * answers anything itself — the same discipline as the timer firing Clock's own
 * actions. Deliberately has no dismiss gesture and no timeout: a peek times out
 * because a message can wait, a ringing phone can't.
 *
 * This exists because qa/make-permanent.sh turns off heads-up notifications, so
 * without it an incoming call on an unlocked phone shows nothing whatsoever.
 */
@Composable
private fun IncomingCallCard(c: CallInfo, onAnswer: () -> Unit, onDecline: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(c.pkg, size = 28.dp)
            Column {
                Text(
                    text = c.caller.toString(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Incoming call",
                    color = Color(0xFFB0B0B0),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Decline first and Answer last, matching where the thumb expects
            // them from every other call UI on the phone.
            if (c.decline != null) {
                CallButton("Decline", DeclineRed, Modifier.weight(1f), onDecline)
            }
            if (c.answer != null) {
                CallButton("Answer", CallGreen, Modifier.weight(1f), onAnswer)
            }
        }
    }
}

@Composable
private fun CallButton(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(tint, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.Black, style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * A call in progress, and for how long.
 *
 * Ends, not centred — the middle of the pill belongs to the camera. Showing the
 * caller's name was tried and abandoned: it only fits by centring the content or
 * spanning the strip, and either way the lens punches a hole through the name for
 * the entire length of the call. The name is one tap away on the real call
 * screen; the thing worth having at a glance is that a call is live and how long
 * it has been running.
 *
 * There is no expanded counterpart on purpose. Anything the island could offer
 * mid-call, the call screen does better, so tapping goes there.
 */
@Composable
private fun CallPill(
    c: CallInfo,
    tick: Long,
    cutout: Rect?,
    statusBarPx: Int,
    quarterTurns: Int,
    onTap: () -> Unit,
) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap) {
        AppIcon(c.pkg, size = 20.dp)
        Text(
            text = formatElapsed(c.elapsedMs(nowOf(tick))),
            color = CallGreen,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/**
 * Counts UP. [formatRemaining] rounds up by a second so a countdown never shows
 * a value it has not reached yet; doing that here would start every call at 0:01.
 */
private fun formatElapsed(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun BatteryBar(percent: Int) {
    Box(
        modifier = Modifier
            .size(width = 34.dp, height = 16.dp)
            .background(Color(0x33FFFFFF), RoundedCornerShape(5.dp))
            .padding(2.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                .background(ChargeGreen, RoundedCornerShape(3.dp)),
        )
    }
}

/** Torch is on. There is no app behind it, so the glyph carries both ends. */
@Composable
private fun TorchPill(cutout: Rect?, statusBarPx: Int, quarterTurns: Int, onTap: () -> Unit) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap) {
        Text("🔦", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "ON",
            color = Color(0xFFFFD54F),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * Brightness for the torch. The slider only appears on a lamp that reports more
 * than one strength level — on an on/off lamp it would be a lie.
 */
@Composable
private fun TorchCard(t: TorchInfo, onLevel: (Int) -> Unit, onOff: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Flashlight", color = Color.White,
                style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onOff) {
                Text("Turn off", color = Color(0xFFFFD54F))
            }
        }
        if (t.maxLevel > 1) {
            // Track the drag locally: the camera callback is the source of truth
            // but it lags the finger, and a slider that snaps back is unusable.
            var level by remember(t.level) { mutableFloatStateOf(t.level.toFloat()) }
            Slider(
                value = level,
                onValueChange = { level = it; onLevel(it.roundToInt()) },
                valueRange = 1f..t.maxLevel.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFFFD54F),
                    activeTrackColor = Color(0xFFFFD54F),
                ),
            )
        }
    }
}

@Composable
private fun ExpandedCard(
    n: IslandNotif,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onReplyFocus: () -> Unit,
) {
    val context = LocalContext.current
    var reply by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    // The window is non-focusable until this flips, so the real text field
    // cannot exist yet — see the stub below.
    var typing by remember { mutableStateOf(false) }
    val replyAction = n.replyAction

    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .animateContentSize()
            // Tap anywhere on the card opens the app at that message, the way
            // the stock banner does. Swipe up is the only way to dismiss.
            .clickable(onClick = onOpen)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(n.pkg, n.smallIcon, 24.dp)
            Text(
                text = n.title.toString(),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            text = n.bigText.toString(),
            color = Color(0xFFD0D0D0),
            style = MaterialTheme.typography.bodyMedium,
        )

        if (replyAction != null && !sent) {
            if (!typing) {
                // A stub, not a text field. The island's window is deliberately
                // non-focusable so a peek never steals the keyboard out of the
                // app underneath — and a field in a non-focusable window can
                // never be focused anyway. Tapping here is what buys the focus.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x1AFFFFFF), RoundedCornerShape(12.dp))
                        .clickable { typing = true; onReplyFocus() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text("Reply…", color = Color(0xFF808080),
                        style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                val requester = remember { FocusRequester() }
                // The window flag was already updated by onReplyFocus(), so by
                // the time this runs there is a focusable window for the IME to
                // attach to. Requesting before that silently does nothing.
                LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
                OutlinedTextField(
                    value = reply,
                    onValueChange = { reply = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    placeholder = { Text("Reply…", color = Color(0xFF808080)) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (replyAction != null && !sent && typing) {
                TextButton(onClick = {
                    val remoteInput = replyAction.remoteInputs!!.first()
                    val results = Bundle().apply { putCharSequence(remoteInput.resultKey, reply) }
                    val fill = Intent()
                    RemoteInput.addResultsToIntent(replyAction.remoteInputs, fill, results)
                    runCatching { replyAction.actionIntent.send(context, 0, fill) }
                    sent = true
                    onDismiss()
                }) { Text("Send") }
            }
            TextButton(onClick = onOpen) { Text("Open") }
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

@Composable
private fun MediaPill(m: MediaInfo, cutout: Rect?, statusBarPx: Int, quarterTurns: Int, onTap: () -> Unit) {
    PillFrame(cutout, statusBarPx, quarterTurns, onTap) {
        AppIcon(m.packageName, size = 20.dp)
        Text(
            text = if (m.playing) "\u25B6" else "\u23F8",
            color = Color(0xFF4CD964),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** App identity art: launcher icon, falling back to the notification's own icon. */
@Composable
private fun AppIcon(
    pkg: String,
    fallback: android.graphics.drawable.Icon? = null,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Read outside graphicsLayer: that lambda is not a composable scope
    val turns = LocalPillTurns.current
    val bitmap = remember(pkg, fallback) {
        runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.recoverCatching {
            fallback!!.loadDrawable(context)!!.toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .graphicsLayer { rotationZ = turns * 90f },
        )
    }
}

@Composable
private fun MediaCard(m: MediaInfo, onCollapse: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .clickable(onClick = onCollapse)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(m.packageName, size = 24.dp)
            Text(m.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (m.artist.isNotBlank()) {
            Text(m.artist, color = Color(0xFFB0B0B0), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tc = m.controller.transportControls
            TextButton(onClick = { tc.skipToPrevious() }) {
                Text("\u23EE", color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { if (m.playing) tc.pause() else tc.play() }) {
                Text(if (m.playing) "\u23F8" else "\u25B6",
                    color = Color.White, style = MaterialTheme.typography.headlineMedium)
            }
            TextButton(onClick = { tc.skipToNext() }) {
                Text("\u23ED", color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
