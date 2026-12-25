package uk.terry.terrytv.data

import kotlinx.coroutines.delay

/** One server's saved lists. Home and away each have their own, so switching never mixes or clears them (v0.8). */
class Source(val away: Boolean, val channels: ChannelRepository, val guide: GuideRepository, val vod: VodRepository)

/**
 * Which server to use (v0.8). Home always wins when it answers; the away login is only for when it
 * doesn't. Null means nothing is set up yet.
 *
 * Any proper answer from home counts, even "wrong password": that is a problem to show, not a
 * reason to go elsewhere. A hotel router at the same address doesn't answer like an Xtream server.
 */
suspend fun chooseAway(
    home: ServerConfig?,
    away: ServerConfig?,
    tries: Int = 2,
    pauseMs: Long = 1_000,
    answers: suspend (ServerConfig) -> Boolean,
): Boolean? {
    if (home == null) return if (away == null) null else true
    if (away == null) return false
    repeat(tries) { i ->
        if (i > 0) delay(pauseMs)
        if (answers(home)) return false
    }
    return true
}

/**
 * Home's favourites found in another server's list, by name: the two number their channels
 * differently. The same full name comes first, as "UK: Dave" and "US: Dave" are not the same channel.
 * Keeps the order; ones the other server doesn't have are left out.
 */
fun favouritesByName(homeKeys: List<String>, channels: List<Channel>): List<String> {
    val merged = mergeVersions(channels)
    val exact = HashMap<String, String>()
    val similar = HashMap<String, Channel>()
    for (versions in merged) {
        val best = versions.first()
        versions.forEach { exact.putIfAbsent(it.rawName, best.key) }
        similar.merge(NameCleaner.groupName(best.rawName), best) { a, b -> minOf(a, b, BEST_FIRST) }
    }
    return homeKeys.mapNotNull { key ->
        val name = key.substringAfter('|')
        exact[name] ?: similar[NameCleaner.groupName(name)]?.key
    }.distinct()
}

/** Best quality first; at equal quality the main feed before Virgin Media or backup feeds (FB2). */
val BEST_FIRST: Comparator<Channel> = compareByDescending<Channel> { it.qualityRank }.thenBy { it.source != null }.thenBy { it.num }

/** Versions of one channel grouped (v0.3): same category, same cleaned name, best first. */
fun mergeVersions(channels: List<Channel>): List<List<Channel>> =
    channels.groupBy { it.categoryId + "|" + NameCleaner.groupName(it.rawName) }.values.map { it.sortedWith(BEST_FIRST) }
