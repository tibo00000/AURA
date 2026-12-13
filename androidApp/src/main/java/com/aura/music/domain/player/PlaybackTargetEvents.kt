package com.aura.music.domain.player

import com.aura.music.data.repository.LocalLibraryRepository

/** Likes follow the target ID; the service collector owns measured listening history. */
internal suspend fun LocalLibraryRepository.recordTargetTransition(trackId: String, contextType: String?, contextId: String?): Boolean {
    val liked = getTrackById(trackId)?.isLiked ?: false
    // History is finalized by the native player's measurement collector, never at transition alone.
    return liked
}
