package dev.kaif.island

import android.app.RemoteInput
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

private val PillShape = RoundedCornerShape(percent = 50)
private val CardShape = RoundedCornerShape(28.dp)
private val IslandBlack = Color(0xFF0A0A0A)

/** Must match IslandService.TAP_LIP_DP so window and content are the same size. */
private val TapLipDp = 34.dp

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
    onTapPill: () -> Unit,
    onCollapse: () -> Unit,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
) {
    if (mode.value == IslandMode.HIDDEN) return

    Box(
        modifier = Modifier.fillMaxWidth().wrapContentSize(Alignment.TopCenter),
    ) {
        if (mode.value == IslandMode.COLLAPSED) {
            when (track.value) {
                Track.NOTIF -> notif.value?.let {
                    Pill(it, cutout.value, statusBarPx.value, onTapPill)
                }
                Track.TIMER -> timer.value?.let {
                    TimerPill(it, tick.value, cutout.value, statusBarPx.value, onTapPill)
                }
                Track.MEDIA -> media.value?.let {
                    MediaPill(it, cutout.value, statusBarPx.value, onTapPill)
                }
            }
        } else {
            ExpandedPager(
                onCollapse = onCollapse,
                notif = notif.value,
                initialPage = initialPage,
                timer = timer.value,
                media = media.value,
                tick = tick.value,
                tracks = tracks,
                onTimerAction = onTimerAction,
                onDismiss = onDismiss,
                onOpen = onOpen,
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
    onTap: () -> Unit,
) {
    PillFrame(cutout, statusBarPx, onTap) {
        AppIcon(t.pkg, size = 20.dp)
        Spacer(Modifier.width(10.dp))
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
    tick: Long,
    tracks: List<Track>,
    onTimerAction: (android.app.Notification.Action) -> Unit,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
) {
    if (notif != null) { ExpandedCard(notif, onDismiss, onOpen); return }
    if (tracks.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, tracks.lastIndex),
        pageCount = { tracks.size },
    )
    Column(
        // Swipe up anywhere on the card to minimise, as well as tapping it
        modifier = Modifier.pointerInput(Unit) {
            detectVerticalDragGestures { _, dy -> if (dy < -12f) onCollapse() }
        },
    ) {
        HorizontalPager(state = pagerState) { page ->
            when (tracks[page]) {
                Track.TIMER -> timer?.let { TimerCard(it, tick, onTimerAction, onCollapse) }
                Track.MEDIA -> media?.let { MediaCard(it, onCollapse) }
                Track.NOTIF -> Unit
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
private fun Pill(n: IslandNotif, cutout: Rect?, statusBarPx: Int, onTap: () -> Unit) {
    PillFrame(cutout, statusBarPx, onTap) {
        AppIcon(n.pkg, n.smallIcon, 20.dp)
    }
}

/**
 * Shared lozenge chrome. The black shape is only [visibleHeight] tall — status
 * bar height, so it hugs the camera — while the outer Box fills the taller
 * window and carries the click, giving a real tap target below the status bar
 * without a fat blob onscreen.
 */
@Composable
private fun PillFrame(
    cutout: Rect?,
    statusBarPx: Int,
    onTap: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val density = LocalDensity.current
    val statusBarH = with(density) { statusBarPx.toDp() }
    val cutoutH = cutout?.let { with(density) { it.height().toDp() } } ?: 0.dp
    val visibleHeight = maxOf(statusBarH, cutoutH + 8.dp, 36.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(visibleHeight + TapLipDp)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(visibleHeight)
                .background(IslandBlack, PillShape)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

@Composable
private fun ExpandedCard(n: IslandNotif, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    var reply by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    val replyAction = n.replyAction

    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(IslandBlack, CardShape)
            .animateContentSize()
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
            modifier = Modifier.clickable(onClick = onOpen),
        )

        if (replyAction != null && !sent) {
            OutlinedTextField(
                value = reply,
                onValueChange = { reply = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Reply…", color = Color(0xFF808080)) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (replyAction != null && !sent) {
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
private fun MediaPill(m: MediaInfo, cutout: Rect?, statusBarPx: Int, onTap: () -> Unit) {
    PillFrame(cutout, statusBarPx, onTap) {
        AppIcon(m.packageName, size = 20.dp)
        Spacer(Modifier.width(10.dp))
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
            modifier = modifier.size(size).clip(CircleShape),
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
