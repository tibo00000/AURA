package com.aura.music.domain.identity

/** Local format validation only; an ISRC is never a resource key. */
fun normalizeIsrc(value: String?): String? {
    val trimmed = value?.trim(' ', '\t', '\r', '\n') ?: return null
    if (trimmed.length != 12 && trimmed.length != 15) return null
    if (compactIsrc.matches(trimmed)) return trimmed
    val text = trimmed.map {
        if (it in 'a'..'z') it.uppercaseChar() else it
    }.joinToString("")
    val compact = when {
        compactIsrc.matches(text) -> text
        formattedIsrc.matches(text) -> text.replace("-", "")
        else -> return null
    }
    return compact
}

private val compactIsrc = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val formattedIsrc = Regex("[A-Z]{2}-[A-Z0-9]{3}-[0-9]{2}-[0-9]{5}")

data class IsrcMerge(val value: String?, val conflict: Boolean)

/** Automatic fill, never an instruction to erase or replace a known code. */
fun mergeIsrc(existing: String?, incoming: String?): IsrcMerge {
    val current = normalizeIsrc(existing)
    val next = normalizeIsrc(incoming)
    return IsrcMerge(current ?: next, current != null && next != null && current != next)
}
