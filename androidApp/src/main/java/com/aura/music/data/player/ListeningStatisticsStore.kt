package com.aura.music.data.player

import android.util.Log
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ListeningJournal
import com.aura.music.domain.player.ListeningMeasurement
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** One IO writer per application. Later cumulative checkpoints replace pending ones for the same attempt. */
class ListeningStatisticsStore(database: AuraDatabase, scope: CoroutineScope, private val onFinalized: () -> Unit) {
    private val journal = ListeningJournal(database) { java.time.Instant.ofEpochMilli(it).toString() }
    private data class Pending(val value: ListeningMeasurement, val acknowledgments: List<CompletableDeferred<Unit>>)
    private val pending = linkedMapOf<String, Pending>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(Dispatchers.IO) {
            while (true) {
                try { if (journal.recoverInterrupted() > 0) runCatching { onFinalized() }; break }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { Log.w("ListeningStatistics", "Recovery deferred"); delay(1_000) }
            }
            for (ignored in wake) {
                while (true) {
                    val next = synchronized(pending) { pending.values.firstOrNull() } ?: break
                    try {
                        journal.save(next.value)
                        synchronized(pending) {
                            if (pending[next.value.id] === next) pending.remove(next.value.id)
                        }
                        next.acknowledgments.forEach { it.complete(Unit) }
                        if (next.value.outcome != "active") runCatching { onFinalized() }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { Log.w("ListeningStatistics", "Measurement persistence deferred"); delay(1_000) }
                }
            }
        }
    }

    fun submit(value: ListeningMeasurement): Deferred<Unit> {
        val completion = CompletableDeferred<Unit>()
        synchronized(pending) {
            val before = pending[value.id]
            if (before?.value?.outcome != null && before.value.outcome != "active" && value.outcome == "active") {
                completion.complete(Unit)
            } else pending[value.id] = Pending(value, before?.acknowledgments.orEmpty() + completion)
        }
        wake.trySend(Unit)
        return completion
    }
}
