package com.sarge.localflix.core

import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.domain.SubEntry
import com.sarge.localflix.core.parser.Subtitles
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SubtitlesTest {
    private val data = JSONObject(File("../testdata/subtitle_cases.json").readText(Charsets.UTF_8))

    @Test
    fun readsSubtitleFilesLikePython() {
        val cases = data.getJSONArray("parse")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val raw = if (c.has("latin1")) c.getString("latin1").toByteArray(Charsets.ISO_8859_1) else c.getString("text").toByteArray(Charsets.UTF_8)
            val got = Subtitles.parse(raw, c.getString("ext"), c.getDouble("fps"))
            val want = c.getJSONArray("cues")
            assertEquals("case $i cue count", want.length(), got.size)
            for (j in 0 until want.length()) {
                val w = want.getJSONArray(j)
                assertEquals("case $i cue $j start", w.getDouble(0), got[j].start, 1e-6)
                assertEquals("case $i cue $j end", w.getDouble(1), got[j].end, 1e-6)
                assertEquals("case $i cue $j text", w.getString(2), got[j].text)
            }
        }
    }

    @Test
    fun writesWebVttLikePython() {
        val v = data.getJSONObject("vtt")
        val ins = v.getJSONArray("in")
        val cues = (0 until ins.length()).map { ins.getJSONArray(it).let { a -> Cue(a.getDouble(0), a.getDouble(1), a.getString(2)) } }
        assertEquals(v.getString("out").trimEnd('\n'), Subtitles.toVtt(cues).trimEnd('\n'))
    }

    @Test
    fun guessesLanguageLikePython() {
        val l = data.getJSONArray("langs")
        for (i in 0 until l.length()) {
            assertEquals(l.getJSONObject(i).getString("stem"), l.getJSONObject(i).getString("lang"), Subtitles.langOf(l.getJSONObject(i).getString("stem")))
        }
    }

    @Test
    fun matchesSubtitlesToMoviesLikePython() {
        val subs = data.getJSONArray("subs")
        val entries = (0 until subs.length()).map {
            val s = subs.getJSONObject(it)
            val name = s.getString("name")
            val stem = name.substringBeforeLast('.')
            SubEntry(
                id = "id$it",
                name = name,
                ext = "SRT",
                lang = Subtitles.langOf(stem),
                kind = s.getString("kind"),
                dir = s.getString("dir"),
                keys = Subtitles.keysFor(stem, s.getString("parent")),
                uploadId = null,
                open = { ByteArray(0) },
            )
        }
        val movies = data.getJSONArray("movies")
        val wants = data.getJSONArray("matches")
        for (i in 0 until wants.length()) {
            val want = wants.getJSONObject(i)
            val m = (0 until movies.length()).map { movies.getJSONObject(it) }.first { it.getString("id") == want.getString("movie") }
            val got = Subtitles.match(entries, m.getString("id"), m.getString("title"), if (m.isNull("year")) null else m.getInt("year"), m.getString("name"), m.getString("folder"))
            val wantSubs: JSONArray = want.getJSONArray("subs")
            assertEquals("matches for ${m.getString("title")}", (0 until wantSubs.length()).map { wantSubs.getJSONArray(it).getString(0) }, got.map { it.name })
            assertEquals("labels for ${m.getString("title")}", (0 until wantSubs.length()).map { wantSubs.getJSONArray(it).getString(1) }, Subtitles.labels(got))
        }
    }
}

