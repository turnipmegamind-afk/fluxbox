package com.fluxbox.app.browser

object TabSelection {
    /** Indeks tab pembuka berdasarkan id, bukan posisi lama. Null bila tab sudah ditutup. */
    fun openerIndex(remainingIds: List<Long>, openerTabId: Long?): Int? =
        openerTabId?.let { id -> remainingIds.indexOf(id).takeIf { it >= 0 } }
}
