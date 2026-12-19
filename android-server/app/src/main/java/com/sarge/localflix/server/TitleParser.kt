package com.sarge.localflix.server

/**
 * Turns a messy release name ("The.Dark.Knight.2008.720p.BluRay.x264-YIFY") into a clean title and year.
 *
 * This is a port of parse_name() in server/lf/core.py. Both are tested against the same list of examples,
 * server/tests/title_cases.json, so the phone and the Windows server always agree. If you change the rules in one,
 * change the other and add a case to that file.
 */
object TitleParser {
    // Words that only ever appear in release names: safe to cut the title at the first one.
    private const val STRONG = "2160p|1080p|1080i|720p|480p|360p|4k|uhd|hdr|hdr10|bluray|blu|ray|brrip|bdrip|webrip|web|webdl|hdrip|dvdrip|dvd|" +
        "hdtv|hdcam|x264|x265|h264|h265|hevc|avc|xvid|divx|aac|ac3|eac3|dts|ddp5|dd5|atmos|10bit|8bit|" +
        "yts|yify|rarbg|ettv|etrg|amzn|5\\.1|7\\.1|mp4|mkv"

    // Short tags and plain words that are ALSO real title words ("I Am Legend", "Dual", "Proper"): they are only dropped
    // when they trail the title in capitals (release groups such as "...-AM"), never from the middle of it.
    private const val WEAK = "dv|nf|am|lt|ag|mx|ts|cam|sub|subs|subbed|dubbed|multi|dual|extended|unrated|remastered|proper|repack|" +
        "bone|galaxyrg|psa|ntb|evo|fgt|sparks|tigole|qxr|ion10"

    private val STRONG_JUNK = Regex("^($STRONG)$", RegexOption.IGNORE_CASE)
    private val JUNK = Regex("^($STRONG|$WEAK)$", RegexOption.IGNORE_CASE)
    private val YEAR = Regex("(?<![0-9])((?:19|20)\\d{2})(?![0-9])")
    private val BRACKET = Regex("[\\[\\(\\{][^\\]\\)\\}]*[\\]\\)\\}]")
    private val WORDS = Regex("[a-z0-9]+")
    private val SEPS = Regex("[._]+")
    private val SPACES = Regex("\\s+")
    private val GROUP_SUFFIX = Regex("-[A-Za-z0-9]+$")
    private val GROUP_SUFFIX_CAPS = Regex("-[A-Z0-9]{2,}$")

    /** Brackets: keep a bare year, keep real words ([Rec]), drop anything that is only release tags. */
    private fun bracket(group: String): String {
        val inner = group.substring(1, group.length - 1).trim()
        if (YEAR.matchEntire(inner) != null) return " $inner "
        val toks = WORDS.findAll(inner.lowercase()).map { it.value }.toList()
        if (toks.isEmpty() || toks.all { JUNK.matches(it) }) return " "
        return " " + inner.replace(SEPS, " ") + " "
    }

    /** Python's str.isupper(): at least one capital and no lower-case letters. */
    private fun isUpper(s: String) = s.any { it.isUpperCase() } && s.none { it.isLowerCase() }

    fun parse(stem: String): Pair<String, Int?> {
        var s = BRACKET.replace(stem) { bracket(it.value) }
        s = SPACES.replace(SEPS.replace(s, " "), " ").trim()
        var year: Int? = null
        val m = YEAR.findAll(s).lastOrNull()
        var parts = s.split(" ")
        if (m != null && m.range.first > 0) {
            year = m.groupValues[1].toInt()
            s = s.substring(0, m.range.first).trim(' ', '-')
            parts = s.split(" ")
        } else {
            val keep = ArrayList<String>()
            for (p in parts) {
                if (STRONG_JUNK.matches(p.trim('-')) && keep.isNotEmpty()) break
                keep += p
            }
            if (keep.size < parts.size) {            // a release tag was found: capitals right before it are group tags
                while (keep.size > 1 && isUpper(keep.last()) && JUNK.matches(keep.last().trim('-'))) keep.removeAt(keep.size - 1)
            }
            parts = keep
        }
        var title = parts.joinToString(" ").trim(' ', '-').ifEmpty { stem }
        if (year == null && GROUP_SUFFIX_CAPS.containsMatchIn(title)) title = GROUP_SUFFIX.replace(title, "")
        return title.trim().ifEmpty { stem } to year
    }
}
