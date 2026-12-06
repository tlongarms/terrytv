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

    // Feed tags: the same channel from another source, such as "(VM)" for the Virgin Media feed (FB2).
    private val feedTag = Regex("\\s*(?:[\\[(]\\s*(VM|VIRGIN(?: MEDIA)?|BACKUP|ALT)\\s*[\\])]|\\bVM\\s*$)", RegexOption.IGNORE_CASE)

    /** Which feed a channel comes from: "Virgin Media", "Backup" or null for the main one. */
    fun source(raw: String): String? {
        val tag = feedTag.find(raw)?.let { m -> (m.groups[1]?.value ?: "VM").uppercase() } ?: return null
        return when {
            tag.startsWith("V") -> "Virgin Media"
            tag == "BACKUP" -> "Backup"
            else -> "Alternative"
        }
    }

    /** Name used to merge versions of one channel: cleaned, without feed tags. */
    fun groupName(raw: String): String {
        var s = clean(raw).replace(feedTag, " ")
        repeat(3) { s = s.replace(suffix, "") }
        return s.lowercase().replace(Regex("[^a-z0-9]"), "")
    }

    private val qualityTag = Regex("\\b(FHD|UHD|4K|HD|SD)\\b", RegexOption.IGNORE_CASE)

    /** The quality tag in a provider name, for the badge: "4K", "FHD", "HD" or "SD" (null if none). */
    fun quality(raw: String): String? {
        val tags = qualityTag.findAll(raw.replace(decorative, " ")).map { it.value.uppercase() }.toList()
        if ("ᴴᴰ" in raw || "\u1D34\u1D30" in raw) return "HD"
        return when (tags.lastOrNull()) {
            "UHD", "4K" -> "4K"
            "FHD" -> "FHD"
            "HD" -> "HD"
            "SD" -> "SD"
            else -> null
        }
    }

    fun clean(raw: String): String {
        var s = raw.replace(decorative, " ")
        s = s.replace(prefix, "")
        // Remove stacked tags such as "HD HEVC".
        repeat(3) { s = s.replace(suffix, "") }
        s = s.replace(spaces, " ").trim()
        return s.ifEmpty { raw.trim() }
    }
}
