package com.sarge.localflix.server

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

class Cue(val start: Double, val end: Double, val text: String)

/** A subtitle file found next to the movies, in a subtitle folder, or uploaded from a device. */
class SubEntry(
    val id: String, val name: String, val ext: String, val lang: String, val kind: String, val dir: String,
    val keys: List<Pair<List<String>, Int?>>, val uploadId: String?, val open: () -> ByteArray,
)

/**
 * Subtitle reading and matching. A port of the subtitle part of server/lf/core.py, checked against the same examples
 * (server/tests/subtitle_cases.json), so both servers read and match subtitle files the same way.
 * Not ported yet: guessing old Chinese/Russian/Greek encodings (those files show as Western text), and subtitles
 * stored inside the video file.
 */
object Subtitles {
    val EXTS = setOf("srt", "vtt", "ass", "ssa", "sub")

    val LANGS: Map<String, String> = linkedMapOf(
        "en" to "English", "eng" to "English", "english" to "English", "tl" to "Tagalog", "tgl" to "Tagalog", "tagalog" to "Tagalog",
        "fil" to "Filipino", "filipino" to "Filipino", "es" to "Spanish", "spa" to "Spanish", "spanish" to "Spanish",
        "fr" to "French", "fre" to "French", "fra" to "French", "french" to "French", "de" to "German", "ger" to "German",
        "deu" to "German", "german" to "German", "it" to "Italian", "ita" to "Italian", "italian" to "Italian",
        "pt" to "Portuguese", "por" to "Portuguese", "portuguese" to "Portuguese", "ru" to "Russian", "rus" to "Russian",
        "russian" to "Russian", "ja" to "Japanese", "jpn" to "Japanese", "japanese" to "Japanese", "ko" to "Korean",
        "kor" to "Korean", "korean" to "Korean", "zh" to "Chinese", "chi" to "Chinese", "zho" to "Chinese", "chinese" to "Chinese",
        "ar" to "Arabic", "ara" to "Arabic", "arabic" to "Arabic", "id" to "Indonesian", "ind" to "Indonesian",
        "indonesian" to "Indonesian", "ms" to "Malay", "may" to "Malay", "malay" to "Malay", "th" to "Thai", "tha" to "Thai",
        "vi" to "Vietnamese", "vie" to "Vietnamese", "hi" to "Hindi", "hin" to "Hindi", "tr" to "Turkish", "tur" to "Turkish",
        "nl" to "Dutch", "dut" to "Dutch", "pl" to "Polish", "pol" to "Polish", "sv" to "Swedish", "swe" to "Swedish",
    )
    private val STOP = setOf("the", "a", "an", "of", "and")
    private val WORDS = Regex("[a-z0-9]+")
    private val LANG_WORD = Regex("\\b(" + LANGS.keys.joinToString("|") + ")\\b", RegexOption.IGNORE_CASE)

    fun tokens(text: String): List<String> = WORDS.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
    fun titleKey(title: String): List<String> = tokens(title).filter { it !in STOP }

    fun langOf(stem: String): String = tokens(stem).asReversed().firstNotNullOfOrNull { LANGS[it] } ?: ""

    // ---------------------------------------------------------------- reading
    fun decode(raw: ByteArray): String {
        if (raw.size >= 3 && raw[0] == 0xEF.toByte() && raw[1] == 0xBB.toByte() && raw[2] == 0xBF.toByte()) return String(raw, 3, raw.size - 3, Charsets.UTF_8)
        if (raw.size >= 2 && ((raw[0] == 0xFF.toByte() && raw[1] == 0xFE.toByte()) || (raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte())))
            return String(raw, Charsets.UTF_16)
        try {
            return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(raw)).toString()
        } catch (_: CharacterCodingException) {
        }
        return String(raw, Charset.forName("windows-1252"))
    }

    private val TIME = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
    private val TAGS = Regex("<[^>]+>|\\{\\\\[^}]*\\}")
    private val BRACES = Regex("\\{[^}]*\\}")
    private val BLANK_LINE = Regex("\\n\\s*\\n")
    private val MICRODVD = Regex("^\\{(\\d+)\\}\\{(\\d+)\\}(.*)$", RegexOption.MULTILINE)

    private fun time(m: MatchResult): Double {
        val g = m.groupValues
        return (g[1].ifEmpty { "0" }).toInt() * 3600 + g[2].toInt() * 60 + g[3].toInt() + g[4].padEnd(3, '0').toInt() / 1000.0
    }

    private fun clean(text: String): String {
        var t = TAGS.replace(text, "")
        t = t.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        return t.replace("\r", "").split("\n").joinToString("\n") { it.trim() }.trim()
    }

    fun parse(raw: ByteArray, ext: String, fps: Double = 23.976): List<Cue> {
        val text = decode(raw).replace("\r\n", "\n").replace("\r", "\n")
        val e = ext.lowercase(Locale.ROOT).trimStart('.')
        val cues = ArrayList<Cue>()
        if (e == "ass" || e == "ssa") {
            var fmt: List<String>? = null
            for (rawLine in text.split("\n")) {
                val line = rawLine.trim()
                val low = line.lowercase(Locale.ROOT)
                if (low.startsWith("format:") && fmt == null && "text" in low) {
                    fmt = line.substringAfter(":").split(",").map { it.trim().lowercase(Locale.ROOT) }
                } else if (low.startsWith("dialogue:") && fmt != null) {
                    val parts = line.substringAfter(":").split(",", limit = fmt.size)
                    if (parts.size < fmt.size) continue
                    val row = fmt.zip(parts).toMap()
                    val a: Double
                    val b: Double
                    try {
                        a = assTime(row["start"] ?: continue); b = assTime(row["end"] ?: continue)
                    } catch (_: Exception) { continue }
                    val body = clean(BRACES.replace(row["text"] ?: "", "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " "))
                    if (body.isNotEmpty()) cues += Cue(a, b, body)
                }
            }
            return cues.sortedBy { it.start }
        }
        if (e == "sub" && MICRODVD.containsMatchIn(text)) {
            for (m in MICRODVD.findAll(text)) {
                val body = clean(m.groupValues[3].replace("|", "\n"))
                if (body.isNotEmpty()) cues += Cue(m.groupValues[1].toInt() / fps, m.groupValues[2].toInt() / fps, body)
            }
            return cues
        }
        for (blk in BLANK_LINE.split(text.trim())) {
            val lines = blk.split("\n")
            for ((i, l) in lines.withIndex()) {
                if ("-->" !in l) continue
                val a = TIME.find(l.substringBefore("-->"))
                val b = TIME.find(l.substringAfter("-->"))
                if (a == null || b == null) break
                val body = clean(lines.drop(i + 1).joinToString("\n"))
                if (body.isNotEmpty()) cues += Cue(time(a), time(b), body)
                break
            }
        }
        return cues
    }

    private fun assTime(v: String): Double {
        val p = v.trim().split(":")
        require(p.size == 3)
        return p[0].toInt() * 3600 + p[1].toInt() * 60 + p[2].toDouble()
    }

    fun toVtt(cues: List<Cue>): String {
        fun f(x: Double): String {
            val h = (x / 3600).toInt()
            val r = x - h * 3600
            val m = (r / 60).toInt()
            return String.format(Locale.US, "%02d:%02d:%06.3f", h, m, r - m * 60)
        }
        val out = StringBuilder("WEBVTT\n\n")
        for (c in cues) out.append(f(c.start)).append(" --> ").append(f(c.end)).append('\n')
            .append(c.text.replace("&", "&amp;").replace("<", "&lt;")).append("\n\n")
        return out.toString().trimEnd('\n').let { it + "\n" }
    }

    // ---------------------------------------------------------------- matching
    /** keys: the movie title (and year) a subtitle file name seems to talk about, plus its folder name if it sits in one. */
    fun keysFor(stem: String, parent: String): List<Pair<List<String>, Int?>> {
        val (t1, y1) = TitleParser.parse(LANG_WORD.replace(stem.replace(".", " "), " "))
        val keys = arrayListOf(titleKey(t1) to y1)
        if (parent.isNotEmpty()) TitleParser.parse(parent).let { (t2, y2) -> keys += titleKey(t2) to y2 }
        return keys
    }

    /** All subtitle entries that belong to a movie, best first (English, then by language, then by name). */
    fun match(entries: List<SubEntry>, movieId: String, title: String, year: Int?, name: String, folder: String): List<SubEntry> {
        val mk = titleKey(title)
        val out = ArrayList<SubEntry>()
        for (e in entries) {
            if (e.kind == "upload") { if (e.uploadId == movieId) out += e; continue }
            if (e.kind == "sidecar" && e.dir == folder) {
                val subStem = e.name.substringBeforeLast('.').lowercase(Locale.ROOT)
                val movieStem = name.lowercase(Locale.ROOT)
                // Same name, or the same name plus a language code (".en", "_eng"). "Alien 2.srt" must not attach to "Alien".
                if (subStem == movieStem || Regex("^" + Regex.escape(movieStem) + "[.\\-_ ][a-z]{2,3}$").matches(subStem)) { out += e; continue }
            }
            for ((sk, sy) in e.keys) {
                if (sk.isEmpty() || mk.isEmpty()) continue
                if (year != null && sy != null && year != sy) continue
                if (sk.filter { it.all(Char::isDigit) }.toSet() != mk.filter { it.all(Char::isDigit) }.toSet()) continue
                val a = sk.toSet(); val b = mk.toSet()
                if (a == b || (a intersect b).size.toDouble() / (a union b).size >= 0.8) { out += e; break }
            }
        }
        return out.sortedWith(compareBy({ it.lang != "English" }, { it.lang }, { it.name }))
    }

    /** "English", then "English 2" for a second English file, and "Subtitles" when the language is unknown. */
    fun labels(list: List<SubEntry>): List<String> {
        val seen = HashMap<String, Int>()
        return list.map { e ->
            val lang = e.lang.ifEmpty { "Subtitles" }
            val n = seen.getOrDefault(lang, 0)
            seen[lang] = n + 1
            if (n == 0) lang else "$lang ${n + 1}"
        }
    }

    fun toVttFromCues(cues: List<Cue>) = toVtt(cues)
}
