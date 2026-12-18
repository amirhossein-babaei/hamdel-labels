package org.hamdel.labels.update

import android.os.Handler
import android.os.Looper
import java.io.File

/** Current update progress, shared by the download service, the notification and the update screen. */
object UpdateState {
    sealed class State {
        object Idle : State()
        data class Downloading(val done: Long, val total: Long, val bytesPerSecond: Double, val retrying: Boolean = false) : State()
        object Verifying : State()
        data class NeedsPermission(val apk: File) : State()
        object Installing : State()
        data class Failed(val message: String, val retry: Boolean) : State()
        object Cancelled : State()
    }

    @Volatile var state: State = State.Idle
        private set
    @Volatile var info: UpdateInfo? = null
    private val listeners = mutableSetOf<(State) -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun set(s: State) {
        state = s
        main.post { listeners.toList().forEach { it(s) } }
    }

    fun listen(l: (State) -> Unit) { listeners += l }
    fun unlisten(l: (State) -> Unit) { listeners -= l }
}
