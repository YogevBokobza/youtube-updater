package com.yogev.youtubeupdater.install

import android.content.Intent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.concurrent.ConcurrentHashMap

sealed interface InstallEvent {
    data class ConfirmationNeeded(val confirm: Intent) : InstallEvent
    data object Progressing : InstallEvent
    data object Success : InstallEvent
    data class Failure(val message: String) : InstallEvent
}

/** Hands PackageInstaller results from [InstallResultReceiver] to the waiting install. */
object InstallEvents {
    private val channels = ConcurrentHashMap<Int, Channel<InstallEvent>>()

    fun open(sessionId: Int): ReceiveChannel<InstallEvent> =
        Channel<InstallEvent>(Channel.UNLIMITED).also { channels[sessionId] = it }

    /** Dropped when nobody is waiting, e.g. the process restarted mid-install. */
    fun post(sessionId: Int, event: InstallEvent) {
        channels[sessionId]?.trySend(event)
    }

    fun close(sessionId: Int) {
        channels.remove(sessionId)?.close()
    }
}
