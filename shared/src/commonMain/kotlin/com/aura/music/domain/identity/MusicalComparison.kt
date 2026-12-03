package com.aura.music.domain.identity

/** Musical evidence only; never authorizes a file operation or rewrites a Track identity. */
enum class MusicalComparison {
    STRONG, APPROXIMATE, DISTINCT, CONFLICT, UNKNOWN;

    val matches: Boolean get() = this == STRONG || this == APPROXIMATE
}

enum class MusicalDecision { NONE, LINK, DISTINCT }

data class MusicalResolution<T>(
    val comparison: MusicalComparison,
    val candidates: List<T> = emptyList(),
    val selected: T? = null,
)

/** Existing technical codecs and feature-specific fallback predicates stay with their callers. */
fun compareMusicalIdentity(
    leftIsrc: String?,
    rightIsrc: String?,
    sameReference: Boolean = false,
    legacyMatch: Boolean = false,
    userDecision: MusicalDecision = MusicalDecision.NONE,
): MusicalComparison {
    if (userDecision == MusicalDecision.LINK) return MusicalComparison.STRONG
    if (userDecision == MusicalDecision.DISTINCT) return MusicalComparison.DISTINCT
    val left = normalizeIsrc(leftIsrc)
    val right = normalizeIsrc(rightIsrc)
    if (left != null && right != null) {
        if (left == right) return MusicalComparison.STRONG
        return if (sameReference) MusicalComparison.CONFLICT else MusicalComparison.DISTINCT
    }
    if (sameReference) return MusicalComparison.STRONG
    return if (legacyMatch) MusicalComparison.APPROXIMATE else MusicalComparison.UNKNOWN
}

/** Multivalued lookup: an edition is never overwritten by another representative of its ISRC. */
class MusicalCodeIndex<T>(values: Iterable<T>, codeOf: (T) -> String?) {
    private val byCode = buildMap<String, MutableList<T>> {
        for (value in values) normalizeIsrc(codeOf(value))?.let { getOrPut(it) { mutableListOf() }.add(value) }
    }

    fun candidates(isrc: String?): List<T> = normalizeIsrc(isrc)?.let { byCode[it] }.orEmpty()
}

/** Automatic selections only. Unknown codes fall back to IDs and cannot bridge distinct codes. */
fun <T> distinctMusicalRepresentatives(
    values: Iterable<T>, idOf: (T) -> String, codeOf: (T) -> String?,
): List<T> {
    val ids = HashSet<String>()
    val codes = HashSet<String>()
    return buildList {
        for (value in values) {
            val id = idOf(value)
            val code = normalizeIsrc(codeOf(value))
            if (!ids.add(id)) continue
            if (code != null && !codes.add(code)) continue
            add(value)
        }
    }
}
