package uk.terry.terrytv.data

import kotlinx.serialization.Serializable

/** A film from the server's VOD list (v0.4). */
@Serializable
data class VodItem(
    val id: Int,
    val name: String,
    val categoryId: String,
    val poster: String? = null,
    val rating: String? = null,
    val year: String? = null,
    /** File type the server stores the film in, used in the play URL, for example "mkv". */
    val ext: String = "mp4",
    val added: Long = 0,
)

/** A series from the server's list; episodes are fetched when it is opened. */
@Serializable
data class SeriesItem(
    val id: Int,
    val name: String,
    val categoryId: String,
    val cover: String? = null,
    val plot: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val added: Long = 0,
)

/** Films and series kept on the device, so the screens open without waiting. */
@Serializable
data class VodCache(
    val savedAt: Long,
    val movieCategories: List<Category>,
    val movies: List<VodItem>,
    val seriesCategories: List<Category>,
    val series: List<SeriesItem>,
    /** When the server first answered "no titles" while saved ones were kept; 0 = it hasn't (v0.7.1). */
    val moviesEmptySince: Long = 0,
    val seriesEmptySince: Long = 0,
)

data class MovieDetail(
    val plot: String?,
    val genre: String?,
    val duration: String?,
    val director: String?,
    val cast: String?,
    val backdrop: String?,
    /** Picture format, when the provider says (v0.7). */
    val video: VideoInfo? = null,
)

data class Episode(
    /** Xtream episode id, used in the play URL. */
    val id: String,
    val season: Int,
    val num: Int,
    val title: String,
    val ext: String,
    val plot: String?,
    val durationSecs: Int,
    val image: String?,
    /** Picture format, when the provider says (v0.7). */
    val video: VideoInfo? = null,
)

data class SeriesDetail(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val backdrop: String?,
    /** Season number to its episodes, in order. */
    val seasons: Map<Int, List<Episode>>,
)

/** Where the user stopped in a film or episode. Key is "m:<film id>" or "e:<episode id>". */
data class ResumePoint(
    val key: String,
    val positionMs: Long,
    val durationMs: Long,
    val updated: Long,
    /** For episodes: the series it belongs to, for Continue watching. */
    val seriesId: Int? = null,
) {
    val fraction: Float get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

fun movieKey(id: Int) = "m:$id"
fun episodeKey(id: String) = "e:$id"

/**
 * Which episode a series page starts on (v0.7.1). [partKey] is the part-watched episode and
 * [doneKey] the last finished one, with when each happened; whichever is more recent decides.
 * Finishing an episode used to send the page back to episode 1.
 */
fun episodeToOffer(all: List<Episode>, partKey: String?, partAt: Long, doneKey: String?, doneAt: Long): Episode? {
    val part = all.firstOrNull { episodeKey(it.id) == partKey }
    val done = all.indexOfFirst { episodeKey(it.id) == doneKey }
    if (part != null && (done < 0 || partAt >= doneAt)) return part
    if (done >= 0) return all.getOrNull(done + 1) ?: all[done]
    return all.firstOrNull()
}
