package com.aura.music.domain.player

/** Inputs are already deduplicated by musical identity. A discovery occupies every third slot. */
fun <T> discoverySequence(discoveries: List<T>, favorites: List<T>): List<T> {
    if (favorites.isEmpty()) return discoveries.shuffled()
    val result = ArrayList<T>(discoveries.size * 3)
    var cycle = favorites.shuffled()
    var index = 0
    fun nextFavorite(): T {
        if (index == cycle.size) { cycle = favorites.shuffled(); index = 0 }
        return cycle[index++]
    }
    for (discovery in discoveries.shuffled()) {
        result.add(nextFavorite()); result.add(nextFavorite()); result.add(discovery)
    }
    return result
}
