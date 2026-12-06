package uk.terry.terrytv.data

/**
 * Turns provider channel names into display names.
 * "❄ OnePlay Ambient 1 ᴴᴰ" -> "OnePlay Ambient 1", "Sky Sports News FHD" -> "Sky Sports News".
 * The raw name is always kept separately for matching.
 */
object NameCleaner {
    // Decorative characters seen in provider names: snowflakes, superscript letters, stars, trademark signs.
    private val decorative = Regex("[\\u2744\\u2745\\u2746\\u2605\\u2606\\u2122\\u00AE\\u1D2C-\\u1D6A\\u02B0-\\u02FF]")

    // Country prefixes such as "UK: ", "UK | ".
    private val prefix = Regex("^\\s*[A-Z]{2,3}\\s*[:|]\\s*")

    // Quality and codec tags at the end of the name.
    private val suffix = Regex("\\s*[\\[(]?\\b(FHD|UHD|4K|HD|SD|HEVC|H265|H\\.265|50FPS|RAW)\\b[\\])]?\\s*$", RegexOption.IGNORE_CASE)

    private val spaces = Regex("\\s{2,}")

    fun clean(raw: String): String {
        var s = raw.replace(decorative, " ")
        s = s.replace(prefix, "")
        // Remove stacked tags such as "HD HEVC".
        repeat(3) { s = s.replace(suffix, "") }
        s = s.replace(spaces, " ").trim()
        return s.ifEmpty { raw.trim() }
    }
}
