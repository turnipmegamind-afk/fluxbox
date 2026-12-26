package com.example.idm.core

import kotlinx.coroutines.delay

/** Exponential backoff: base, 2x, 4x, ... dibatasi [maxMillis]. */
data class Backoff(val baseMillis: Long = 1_000, val maxMillis: Long = 30_000, val maxRetries: Int = 5) {
    fun delayFor(attempt: Int): Long = minOf(maxMillis, baseMillis shl (attempt - 1).coerceIn(0, 20))
}

/** Token bucket sederhana. Aman dipakai bersama oleh banyak koneksi. 0 berarti tanpa batas. */
class RateLimiter(
    @Volatile var bytesPerSecond: Long,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private var nextFree = Long.MIN_VALUE

    /** Memesan jatah [bytes] dan mengembalikan lama tunggu dalam milidetik. */
    @Synchronized
    fun reserve(bytes: Int): Long {
        val rate = bytesPerSecond
        if (rate <= 0) return 0
        val now = nanoTime()
        val start = if (nextFree == Long.MIN_VALUE) now else maxOf(nextFree, now - BURST_NANOS)
        nextFree = start + bytes * 1_000_000_000L / rate
        return ((nextFree - now) / 1_000_000).coerceAtLeast(0)
    }

    suspend fun acquire(bytes: Int) {
        val wait = reserve(bytes)
        if (wait > 0) delay(wait)
    }

    private companion object {
        const val BURST_NANOS = 200_000_000L
    }
}
