package com.aura.music.data.player

import android.os.SystemClock

/** An intent is consumed only by the matching, observed player transition. */
class ListeningControlSignals {
    private data class Signal(val occurrence: String, val reason: String, val time: Long)
    private var signal: Signal? = null
    @Synchronized fun mark(occurrence: String?, reason: String) {
        if (occurrence != null) signal = Signal(occurrence, reason, SystemClock.elapsedRealtime())
    }
    @Synchronized fun consume(occurrence: String): String? {
        val value = signal ?: return null
        if (SystemClock.elapsedRealtime() - value.time > 5_000) { signal = null; return null }
        if (value.occurrence != occurrence) return null
        signal = null
        return value.reason
    }
    @Synchronized fun clear() { signal = null }
}
