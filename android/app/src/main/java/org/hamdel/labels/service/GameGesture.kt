package org.hamdel.labels.service

/*
 * How a double tap on a game item reaches the game.
 *
 *  - While a screen reader's touch exploration is on, Android's touch explorer sits AFTER the gesture injector in the
 *    input filter chain (AccessibilityInputFilter: injector -> magnifier -> TouchExplorer). A gesture sent with
 *    dispatchGesture() is therefore treated like a finger of the user: a one-finger tap becomes touch exploration,
 *    never a touch for the app.
 *  - Android 11+: for the time of the gesture, a small "touch exploration passthrough region" around the point where
 *    it starts (AccessibilityService.setTouchExplorationPassthroughRegion). A touch that starts there reaches the app
 *    as it is. Android keeps ONE such region per display for all services and has no way to read it, so it is set
 *    only while touch exploration is on, only for our gesture, and cleared afterwards only when we were the ones who
 *    set it (see GameController). If another service uses its own region at the same moment, the two can still meet.
 *  - Android 7 to 10 have no passthrough region: there the gesture is not sent at all and the user hears why.
 *  - The layer stops taking touches first (FLAG_NOT_TOUCHABLE), and the gesture waits two frames + 100 ms so the
 *    window change is in effect; it starts 150 ms after the screen reader's own double tap; taps last 120 ms (settable
 *    60-300 ms; Unity reads input once per frame), long press 800 ms, swipes at least 200 ms.
 *  - A cancelled or refused gesture is sent once more after 300 ms; if that fails too, the user hears it.
 *  - Gestures run one after another (a new injected gesture would cancel the one still running).
 *
 * Plain Kotlin (no Android): the ordering is unit-tested with a fake port.
 */
class PassThroughGesture(private val port: Port) {
    interface Port {
        /** Make the layer let touches through (false) or take them (true); call [applied] once the change is in effect. */
        fun setTouchable(touchable: Boolean, applied: () -> Unit)
        /** A touch starting in [box] (screen pixels) skips the screen reader's touch exploration; null clears it. */
        fun passthrough(box: Box?)
        /** Send the gesture; [done] gets true when it completed, false when cancelled. False = could not be sent. */
        fun dispatch(gesture: Any, done: (Boolean) -> Unit): Boolean
        /** Run [r] after [ms] on the main thread. */
        fun later(ms: Long, r: () -> Unit)
        /** What happened to a gesture (for the diagnostic log and the optional announcement). */
        fun result(result: Result, attempt: Int)
    }

    enum class Result { SENT, CANCELLED, REFUSED, FAILED }

    private class Job(val gesture: Any, val start: Box?, val after: (Boolean) -> Unit)

    private val queue = ArrayDeque<Job>()
    private var busy = false
    private var layerOpen = false

    /** Gestures waiting or running. */
    val inFlight: Int get() = queue.size + (if (busy) 1 else 0)

    /** Send [gesture], which starts at [start] (screen pixels, for the passthrough region); [after] gets the outcome. */
    fun run(gesture: Any, start: Box?, after: (Boolean) -> Unit = {}) {
        queue.addLast(Job(gesture, start, after))
        if (!busy) next()
    }

    private fun next() {
        val job = queue.removeFirstOrNull() ?: return
        busy = true
        // Let the screen reader finish its own double tap first.
        port.later(PRE_DELAY_MS) {
            if (!layerOpen) {
                layerOpen = true
                port.setTouchable(false) { port.later(SETTLE_MS) { send(job, 1) } }
            } else send(job, 1)
        }
    }

    private fun send(job: Job, attempt: Int) {
        port.passthrough(job.start)
        var finished = false
        fun end(ok: Boolean, refused: Boolean) {
            if (finished) return
            finished = true
            port.passthrough(null)
            when {
                ok -> { port.result(Result.SENT, attempt); finish(job, true) }
                else -> {
                    port.result(if (refused) Result.REFUSED else Result.CANCELLED, attempt)
                    if (attempt == 1) port.later(RETRY_MS) { send(job, 2) }
                    else { port.result(Result.FAILED, attempt); finish(job, false) }
                }
            }
        }
        val accepted = try { port.dispatch(job.gesture) { ok -> end(ok, false) } } catch (_: Exception) { false }
        if (!accepted) end(false, true)
    }

    private fun finish(job: Job, ok: Boolean) {
        // The game sees the whole touch before the layer takes touches again.
        port.later(RESTORE_DELAY_MS) {
            busy = false
            if (queue.isEmpty() && layerOpen) { layerOpen = false; port.setTouchable(true) {} }
            job.after(ok)
            if (!busy && queue.isNotEmpty()) next()
        }
    }

    companion object {
        /** After the screen reader's double tap (its click arrives as soon as the second tap ends). */
        const val PRE_DELAY_MS = 150L
        /** After the window change was drawn (two frames), a moment more for the input system. */
        const val SETTLE_MS = 100L
        /** A cancelled or refused gesture is sent once more after this. */
        const val RETRY_MS = 300L
        /** After the gesture ended, before the layer takes touches again. */
        const val RESTORE_DELAY_MS = 200L

        const val TAP_DEFAULT_MS = 120L
        const val TAP_MIN_MS = 60L
        const val TAP_MAX_MS = 300L
        const val LONG_PRESS_MS = 800L
        const val SWIPE_MIN_MS = 200L
        /** Half the side of the passthrough square around the start of a gesture, in dp. */
        const val PASSTHROUGH_HALF_DP = 24

        fun tapMs(pref: Int): Long = pref.toLong().coerceIn(TAP_MIN_MS, TAP_MAX_MS)
        fun swipeMs(ms: Long): Long = maxOf(ms, SWIPE_MIN_MS)
    }
}

/** The last game-mode events (detection, readings, gestures, layer flags), for "Copy diagnostic log". In memory only. */
object GameDiag {
    const val MAX = 50
    private val lines = ArrayDeque<String>()
    var clock: () -> Long = { System.currentTimeMillis() }

    @Synchronized fun log(tag: String, msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date(clock()))
        lines.addLast("$t [$tag] $msg")
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized fun events(): List<String> = lines.toList()
    @Synchronized fun clear() = lines.clear()

    fun dump(header: List<String>): String = (header + "---" + events().ifEmpty { listOf("(no game-mode events yet)") }).joinToString("\n")
}
