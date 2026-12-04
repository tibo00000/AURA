package com.aura.music.domain.identity

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** UI-confined publication holder; a stale result is never readable for a different request/account. */
class AsyncIndexState<T> {
    private data class Ready<T>(val request: Any, val value: T)
    private var requested: Any? = null
    private var ready by mutableStateOf<Ready<T>?>(null)

    fun valueFor(request: Any): T? = ready?.takeIf { it.request === request }?.value

    suspend fun rebuild(request: Any, build: suspend () -> T) {
        requested = request
        val result = withContext(Dispatchers.Default) { build() }
        currentCoroutineContext().ensureActive()
        if (requested === request) ready = Ready(request, result)
    }
}

/** Compare immutable snapshot identities in O(1), without comparing the entire library on the UI. */
private class SnapshotIdentity(private val value: Any?) {
    override fun equals(other: Any?) = other is SnapshotIdentity && other.value === value
    override fun hashCode() = 0
}

@Composable
fun <T> rememberAsyncIndex(empty: T, vararg snapshots: Any?, build: suspend () -> T): T {
    val request = remember(*snapshots.map { SnapshotIdentity(it) }.toTypedArray()) { Any() }
    val publication = remember { AsyncIndexState<T>() }
    LaunchedEffect(request) { publication.rebuild(request, build) }
    return publication.valueFor(request) ?: empty
}
