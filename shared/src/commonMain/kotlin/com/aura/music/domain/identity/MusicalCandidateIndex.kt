package com.aura.music.domain.identity

/** Immutable, multivalued proposal index. It never rewrites or merges its inputs. */
class MusicalCandidateIndex<T>(
    values: List<T>,
    private val codeOf: (T) -> String?,
    referencesOf: (T) -> List<String>,
    keyOf: (T) -> String?,
) {
    private val references = mutableMapOf<String, MutableList<T>>()
    private val codes = mutableMapOf<String, MutableList<T>>()
    private val keys = mutableMapOf<String, MutableList<T>>()

    init {
        for (value in values) {
            referencesOf(value).distinct().forEach { references.getOrPut(it) { mutableListOf() }.add(value) }
            normalizeIsrc(codeOf(value))?.let { codes.getOrPut(it) { mutableListOf() }.add(value) }
            keyOf(value)?.let { keys.getOrPut(it) { mutableListOf() }.add(value) }
        }
    }

    fun resolve(isrc: String?, refs: List<String> = emptyList(), key: String? = null): MusicalResolution<T> {
        val referenced = refs.flatMap { references[it].orEmpty() }.distinct()
        if (referenced.isNotEmpty()) return selectMusicalCandidates(referenced, isrc, codeOf, sameReference = true)
        normalizeIsrc(isrc)?.let { code -> codes[code]?.let {
            return MusicalResolution(MusicalComparison.STRONG, it, it.firstOrNull())
        } }
        return selectMusicalCandidates(keys[key].orEmpty(), isrc, codeOf, legacyMatch = true)
    }
}

/** An unknown code cannot select between contradictory recordings through a weak key. */
fun <T> selectMusicalCandidates(
    values: List<T>, isrc: String?, codeOf: (T) -> String?,
    sameReference: Boolean = false, legacyMatch: Boolean = false,
): MusicalResolution<T> {
    if (sameReference && values.mapNotNull { normalizeIsrc(codeOf(it)) }.distinct().size > 1) {
        return MusicalResolution(MusicalComparison.CONFLICT, values)
    }
    val groups = values.groupBy { compareMusicalIdentity(isrc, codeOf(it), sameReference, legacyMatch) }
    groups[MusicalComparison.CONFLICT]?.let { return MusicalResolution(MusicalComparison.CONFLICT, it) }
    for (quality in listOf(MusicalComparison.STRONG, MusicalComparison.APPROXIMATE)) {
        groups[quality]?.let { matches ->
            val ambiguous = quality == MusicalComparison.APPROXIMATE &&
                matches.mapNotNull { normalizeIsrc(codeOf(it)) }.distinct().size > 1
            return MusicalResolution(quality, matches, if (ambiguous) null else matches.firstOrNull())
        }
    }
    return MusicalResolution(if (MusicalComparison.DISTINCT in groups) MusicalComparison.DISTINCT else MusicalComparison.UNKNOWN)
}
