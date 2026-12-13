package com.aura.music.data.metadata

import com.aura.music.data.local.TrackEntity
internal typealias IsrcReviewChoice = com.aura.music.data.local.MetadataReviewChoice

internal data class IsrcReviewEntry(
    val track: TrackEntity,
    val status: String,
    val choice: IsrcReviewChoice?,
    val decidedAt: Long?,
    val lookup: IsrcReviewChoice? = null,
    val lookupStatus: String? = null,
)

private val whitespace = Regex("\\s+")
internal fun hasDifferentTitle(target: String, chosen: String): Boolean =
    !target.trim().replace(whitespace, " ").equals(chosen.trim().replace(whitespace, " "), ignoreCase = true)
