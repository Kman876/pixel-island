package dev.kaif.island

/**
 * Hands notifications from NotifListener to IslandService. Both run in this
 * process; if the service isn't up yet, events wait in [pending].
 */
object IslandBus {
    private val pending = ArrayDeque<IslandNotif>()

    @Volatile
    var sink: ((IslandNotif) -> Unit)? = null
        set(value) {
            field = value
            if (value != null) synchronized(pending) {
                while (pending.isNotEmpty()) value(pending.removeFirst())
            }
        }

    /**
     * Latest countdown, or null when it is cancelled/finished.
     *
     * Replays on attach, exactly like [sink]. The listener binds as soon as the
     * app is installed but IslandService only starts a moment later, so without
     * this a timer already running is posted into a null sink and lost — which
     * is why the countdown vanished after every reinstall or reboot.
     */
    @Volatile
    var timerSink: ((TimerInfo?) -> Unit)? = null
        set(value) {
            field = value
            lastTimer?.let { value?.invoke(it) }
        }

    @Volatile
    private var lastTimer: TimerInfo? = null

    /**
     * Live call, or null when it ends. Replays on attach for the same reason the
     * timer does: the listener binds before IslandService is up, so a call
     * already in progress through a restart would otherwise be posted into a
     * null sink and lost.
     */
    @Volatile
    var callSink: ((CallInfo?) -> Unit)? = null
        set(value) {
            field = value
            lastCall?.let { value?.invoke(it) }
        }

    @Volatile
    private var lastCall: CallInfo? = null

    fun post(n: IslandNotif) {
        val s = sink
        if (s != null) s(n) else synchronized(pending) { pending.addLast(n) }
    }

    fun postTimer(t: TimerInfo) {
        lastTimer = t
        timerSink?.invoke(t)
    }

    fun postCall(c: CallInfo) {
        lastCall = c
        callSink?.invoke(c)
    }

    fun callRemoved(key: String) {
        if (lastCall?.key != key) return
        lastCall = null
        callSink?.invoke(null)
    }

    fun timerRemoved(key: String) {
        if (lastTimer?.key != key) return
        lastTimer = null
        timerSink?.invoke(null)
    }

    /** Fired when a notification leaves the shade, so the island stops offering it. */
    @Volatile
    var notifRemovedSink: ((String) -> Unit)? = null

    fun notifRemoved(key: String) { notifRemovedSink?.invoke(key) }

}
