package com.aura.music.data.local

import kotlinx.serialization.Serializable

/** Local decision snapshot, independent from the target metadata and its audio source. */
@Serializable
data class MetadataReviewChoice(
    val catalogueId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Int? = null,
    val isrc: String,
    val automatic: Boolean = false,
)
