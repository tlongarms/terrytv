package uk.terry.terrytv.update

import uk.terry.terrytv.BuildConfig

/**
 * "What's new" shown once after an update (v0.5.1). Add an entry for every release, keyed by
 * versionCode, in plain words for the people watching. Keep each list to three or four lines.
 */
object ReleaseNotes {
    private val FAMILY = BuildConfig.APPLICATION_ID.endsWith(".family")

    val byVersion: Map<Int, Pair<String, List<String>>> = mapOf(
        21 to ("0.8.0" to listOfNotNull(
            "Watch away from home: when your home server can't be reached, TerryTV goes straight to your TV provider, and back again when it can".takeIf { !FAMILY },
            "Set it up once in Settings, Away from home, with your provider's address and login".takeIf { !FAMILY },
            "Favourites are matched up by name the first time, then each place keeps its own".takeIf { !FAMILY },
        )),
        20 to ("0.7.2" to listOf(
            "Live channels that played with no sound now have it",
            "Stream info (OK twice while watching) also shows the channel's sound format",
        )),
        19 to ("0.7.1" to listOf(
            "Films and Series no longer disappear when the provider has a problem: your saved list stays and TerryTV tries again",
            "A series opens on the next episode after the last one you finished, not back at episode 1",
            "Film pages no longer get stuck on \"Loading details…\"",
            "Settings: the Refresh button now says it covers films and series too",
        )),
        18 to ("0.7.0" to listOfNotNull(
            "Recordings: press ☰ on a programme in the guide to record it, or every episode".takeIf { !FAMILY },
            "A Recordings tab in the top bar: watch them, even while still recording; hold OK to stop or delete".takeIf { !FAMILY },
            "Dispatcharr does the recording, so several can run at once with the TV off".takeIf { !FAMILY },
            "Typing boxes in Settings and search no longer trap the remote: press OK to type, Done to finish",
            "Search on Home: type part of a channel's name or number to find it",
            "Catch up from the guide: OK on a programme that has finished, or ☰ for the last few days",
            "Films and episodes this TV can't play (such as 4K) are marked ⚠ before you press play",
        )),
        17 to ("0.6.4" to listOf(
            "Clearer messages when a video is in a format this Fire TV can't play, or when your broadband provider is blocking it",
        )),
        16 to ("0.6.3" to listOf(
            "If a film or episode won't play, TerryTV lets Terry know what went wrong so he can fix it",
        )),
        15 to ("0.6.2" to listOfNotNull(
            "Pause live TV with ⏯. Channels with catch-up can stay paused as long as you like",
            "⏪ restarts the programme you're watching, on channels with catch-up",
            "☰ → Catch up on this channel lists the last few days of programmes to watch",
            "☰ → Watch two channels side by side, or put a second channel in the corner".takeIf { BuildConfig.DUAL_VIEW },
            "With two channels, ⏯ switches layout, ◀ ▶ picks a side, and ☰ chooses which has sound".takeIf { BuildConfig.DUAL_VIEW },
            "Films and shows your broadband provider was blocking should now play",
        )),
        12 to ("0.5.4" to listOf(
            "The channel banner shows the episode and a short description of what's on",
            "Hold OK on a film or series poster for Details, Play, Favourite and Mark as watched",
            "Films and series added in the last week get a NEW badge",
            "History in Films and Series, and ⏪ / ⏩ jump through long lists by letter",
            "Settings has a Remote guide; Home shows when the channel list was last updated",
            "TerryTV opens faster, and Back on Home asks before leaving",
            "Surprise me in Films and Series, plus hide and reorder their categories in Settings",
            "Settings: 12 or 24 hour clock, highlight colour, poster size and Clear buttons",
            "\"Are you still watching?\" after 4 hours without a button press, and a fresh list every morning",
        )),
        11 to ("0.5.3" to listOf(
            "Continue watching on Home, next episode countdown, and Resume or Start over when you go back to an episode",
            "Mark films, episodes and whole seasons as watched, plus Sort and Unwatched only in Films and Series",
            "Your subtitle and audio choice carries on; in a film, ⏪ jumps back 10 s with subtitles for a moment",
            "Live TV: ☰ volume boost for quiet channels, a Reconnected note, and Back shows which channel it goes to",
            "The guide remembers where you were and shows progress on what's on now",
            "Clearer messages when something won't play, and hold Back to jump Home",
        )),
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

    /** Notes for every version after [seen] up to [current], newest first, at most three releases. */
    fun since(seen: Int, current: Int): List<Pair<String, List<String>>> =
        byVersion.filter { (code, notes) -> code in (seen + 1)..current && notes.second.isNotEmpty() }.toSortedMap(compareByDescending { it }).values.take(3)
}
