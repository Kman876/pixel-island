package dev.kaif.island

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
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
 */
class TapCatcher(context: Context, private val onTap: () -> Unit) : FrameLayout(context) {

    var interceptTaps: Boolean = true
    var onBack: (() -> Unit)? = null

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
        if (ev.actionMasked == MotionEvent.ACTION_UP) onTap()
        return true
    }
}
