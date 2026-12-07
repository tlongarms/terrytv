package uk.terry.terrytv.update

/**
 * "What's new" shown once after an update (v0.5.1). Add an entry for every release, keyed by
 * versionCode, in plain words for the people watching. Keep each list to three or four lines.
 */
object ReleaseNotes {
    val byVersion: Map<Int, Pair<String, List<String>>> = mapOf(
        10 to ("0.5.2" to listOf(
            "★ Favourites is always in the Films and Series lists, ready for your first one",
            "Updates are noticed sooner, whenever you come back to TerryTV",
            "Settings has a place to name this TV",
        )),
        9 to ("0.5.1" to listOf(
            "Favourite series and films: hold OK on a poster, or use ★ Favourite on its page",
            "★ Favourites now sits at the top of Films and Series",
            "Favourite series show NEW when episodes have been added since you last looked",
            "This message, so you know what changed after each update",
        )),
        8 to ("0.5.0" to listOf(
            "Updates now arrive by themselves: press OK when TerryTV offers one",
            "Channel rows show the name of what is on next",
            "Virgin Media versions of a channel are merged into one, choose them with ☰",
            "Series episodes that would not play now play",
        )),
    )

    /** Notes for every version after [seen] up to [current], newest first, at most two releases. */
    fun since(seen: Int, current: Int): List<Pair<String, List<String>>> =
        byVersion.filterKeys { it in (seen + 1)..current }.toSortedMap(compareByDescending { it }).values.take(2)
}
