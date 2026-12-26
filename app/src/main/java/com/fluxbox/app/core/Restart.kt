package com.fluxbox.app.core

enum class RemoteChangeAction { RETRY_FROM_ZERO, SINGLE_STREAM, FAIL }

/** Batas ulang saat server mengubah file di tengah unduhan. */
class RemoteChangePolicy(private val maxRestarts: Int = 2) {
    private var restarts = 0
    var singleStream = false
        private set

    fun onRemoteChanged(): RemoteChangeAction = when {
        restarts < maxRestarts -> {
            restarts++
            RemoteChangeAction.RETRY_FROM_ZERO
        }
        !singleStream -> {
            singleStream = true
            RemoteChangeAction.SINGLE_STREAM
        }
        else -> RemoteChangeAction.FAIL
    }

    fun reset() {
        restarts = 0
        singleStream = false
    }
}
