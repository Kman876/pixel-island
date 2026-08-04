package dev.kaif.island

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout

/**
 * Wraps the ComposeView so pill taps never depend on Compose being composed.
 *
 * ComposeView is a ViewGroup: its inner AndroidComposeView child consumes
 * touches, so an OnTouchListener on it is never consulted. That left tap-to-
 * expand riding on Compose's `clickable`, which does not exist until the first
 * composition — a race that made expansion intermittently dead.
 *
 * In collapsed states we intercept DOWN here, before any child sees it. In
 * expanded states we intercept nothing, so buttons and the reply field work.
 *
 * Because it intercepts, it also has to be the one to tell a tap from a swipe:
 * it used to fire [onTap] on any ACTION_UP, so dragging the pill upward read as
 * a tap and expanded the very thing you were trying to push away.
 */
class TapCatcher(
    context: Context,
    private val onTap: () -> Unit,
    private val onSwipeUp: () -> Unit = {},
) : FrameLayout(context) {

    var interceptTaps: Boolean = true
    var onBack: (() -> Unit)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f

    init { isFocusableInTouchMode = true }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            onBack?.invoke()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        interceptTaps && ev.actionMasked == MotionEvent.ACTION_DOWN

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!interceptTaps) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> downY = ev.rawY
            MotionEvent.ACTION_UP -> {
                // Only upward travel counts. Downward is left as a tap: the pill
                // hangs off the top edge, so a finger sliding down off it is
                // someone reaching for it, not dismissing it.
                if (ev.rawY - downY < -slop) onSwipeUp() else onTap()
            }
        }
        return true
    }
}
