package com.aura.music.domain.player

import com.aura.music.data.repository.LocalLibraryRepository

/** Receives MediaItem.mediaId, never a stream resource ID. No change to historical statistics policy. */
internal suspend fun LocalLibraryRepository.recordTargetTransition(trackId: String, contextType: String?, contextId: String?): Boolean {
    val liked = getTrackById(trackId)?.isLiked ?: false
    recordHistoryItem(trackId, contextType, contextId)
    return liked
}
