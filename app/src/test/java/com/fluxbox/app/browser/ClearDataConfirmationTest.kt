package com.fluxbox.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearDataConfirmationTest {
    @Test fun clearingOnlyHappensAfterConfirm() {
        val state = ClearDataConfirmation()
        assertFalse(state.pending)
        assertFalse(state.confirm())
        state.request()
        assertTrue(state.pending)
        assertTrue(state.confirm())
        assertFalse(state.pending)
        assertFalse(state.confirm())
    }

    @Test fun dismissCancelsPendingClear() {
        val state = ClearDataConfirmation()
        state.request()
        state.dismiss()
        assertFalse(state.pending)
        assertFalse(state.confirm())
    }
}
