package com.fluxbox.app.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** "Hapus data" harus dikonfirmasi lewat dialog sebelum data benar-benar dihapus. */
class ClearDataConfirmation {
    var pending by mutableStateOf(false)
        private set

    fun request() {
        pending = true
    }

    fun dismiss() {
        pending = false
    }

    /** True hanya sekali setelah [request], dan mereset status. */
    fun confirm(): Boolean {
        if (!pending) return false
        pending = false
        return true
    }
}
