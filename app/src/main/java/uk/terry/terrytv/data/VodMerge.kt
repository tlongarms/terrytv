package uk.terry.terrytv.data

/** One half of the VOD list as fetched: films with their categories, or series with theirs. */
class VodPart<T>(
    val categories: Result<List<Category>>,
    val items: Result<List<T>>,
)

/** A list that could not be refreshed (v0.7.1), for the Issue Log. [kept] is how many saved titles still show. */
data class VodProblem(val list: String, val reason: String, val kept: Int)

data class VodMerge(val cache: VodCache, val problems: List<VodProblem>)

/** How long a saved list outlives a server that keeps answering "no titles" before that is believed. */
const val VOD_EMPTY_GRACE_MS = 3L * 24 * 60 * 60 * 1000

/**
 * Combines a refresh with the saved copy (v0.7.1). Films and series are judged separately: a list
 * that failed keeps its saved copy, so a bad moment at the provider never empties Films or Series.
 * An empty answer where there were titles before also counts as a failure, until it has lasted
 * [VOD_EMPTY_GRACE_MS] (VOD really was switched off).
 */
fun mergeVod(old: VodCache?, films: VodPart<VodItem>, series: VodPart<SeriesItem>, now: Long): VodMerge {
    val problems = mutableListOf<VodProblem>()
    val f = mergePart("Films", old?.movieCategories.orEmpty(), old?.movies.orEmpty(), old?.moviesEmptySince ?: 0L, films, now, problems)
    val s = mergePart("Series", old?.seriesCategories.orEmpty(), old?.series.orEmpty(), old?.seriesEmptySince ?: 0L, series, now, problems)
    // After a failure the old time stays, so the next start tries again instead of waiting half a day.
    val savedAt = if (problems.isEmpty()) now else old?.savedAt ?: 0L
    return VodMerge(VodCache(savedAt, f.categories, f.items, s.categories, s.items, f.emptySince, s.emptySince), problems)
}

private class Merged<T>(val categories: List<Category>, val items: List<T>, val emptySince: Long)

private fun <T> mergePart(
    list: String,
    oldCategories: List<Category>,
    oldItems: List<T>,
    oldEmptySince: Long,
    part: VodPart<T>,
    now: Long,
    problems: MutableList<VodProblem>,
): Merged<T> {
    val items = part.items.getOrElse {
        problems += VodProblem(list, it.message ?: it.javaClass.simpleName, oldItems.size)
        return Merged(oldCategories, oldItems, oldEmptySince)
    }
    if (items.isEmpty() && oldItems.isNotEmpty()) {
        val since = if (oldEmptySince > 0) oldEmptySince else now
        if (now - since < VOD_EMPTY_GRACE_MS) {
            problems += VodProblem(list, "The server sent an empty list", oldItems.size)
            return Merged(oldCategories, oldItems, since)
        }
    }
    val categories = part.categories.getOrElse {
        problems += VodProblem("$list categories", it.message ?: it.javaClass.simpleName, oldCategories.size)
        oldCategories
    }
    return Merged(categories, items, 0L)
}
