package com.aura.music.data.repository

import com.aura.music.data.local.TrackEntity
import java.time.OffsetDateTime

/** Keep the earliest known addition, even when a re-upload refreshes uploaded_at. */
internal fun cloudLibraryAddedAt(uploadedAt: String?, existing: TrackEntity?, now: Long): Long {
    if (existing?.canonicalAudioSourceType == "local") return existing.createdAt
    val cloudDate = uploadedAt?.let { value ->
        runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
    }
    val knownDate = existing?.createdAt?.takeIf { it > 0 } ?: now
    return cloudDate?.let { minOf(it, knownDate) } ?: existing?.createdAt ?: now
}
