package com.aura.music.ui.utils

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.aura.music.AuraApplication
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.domain.identity.rememberAsyncIndex

/** One owner per screen. Rows receive this index; they never build their own. */
@Composable
fun rememberTrackLookupIndex(
    allLibraryTracks: List<TrackListRow> = emptyList(),
    cloudFiles: List<SyncedFileResponseData>? = null,
    syncedCloudTrackIds: Set<String> = emptySet(),
): TrackLookupIndex {
    val container = (LocalContext.current.applicationContext as AuraApplication).container
    val observedOwner by container.authSessionManager.sessionScope.collectAsState()
    val actualOwner = runCatching { container.authSessionManager.captureScope() }.getOrNull()
    val owner = observedOwner.takeIf { it == actualOwner } ?: actualOwner
    val observedFiles by container.cloudFileRepository.cachedCloudFiles.collectAsState()
    val observedIds by container.cloudFileRepository.syncedTrackIds.collectAsState()
    val wantsCloud = cloudFiles != null || syncedCloudTrackIds.isNotEmpty()
    // Observe live invalidations, but always read the authoritative account-scoped snapshot.
    val authoritative = if (wantsCloud) container.cloudFileRepository.currentCachedCloudFiles() else emptyList()
    val currentFiles = if (observedFiles === authoritative) observedFiles else authoritative
    val authoritativeIds = if (wantsCloud) container.cloudFileRepository.getCachedCloudTrackIds() else emptySet()
    val currentIds = if (observedIds === authoritativeIds) observedIds else authoritativeIds
    return rememberAsyncIndex(TrackLookupIndex.EMPTY, allLibraryTracks, currentFiles, currentIds, owner) {
        val built = TrackLookupIndex.buildAsync(allLibraryTracks, currentFiles, currentIds)
        if (container.authSessionManager.sessionScope.value == owner) built else TrackLookupIndex.EMPTY
    }
}
