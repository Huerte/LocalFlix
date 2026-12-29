package com.sarge.localflix.domain.usecase

import com.sarge.localflix.AudioInfo
import com.sarge.localflix.PlayRequest
import com.sarge.localflix.SubTrack
import com.sarge.localflix.data.subtitle.OnlineSubtitleRepositoryImpl
import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.EraBucket
import com.sarge.localflix.domain.model.SortDirection
import com.sarge.localflix.domain.model.SortField
import com.sarge.localflix.domain.model.SuggestionBadgeKind
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.domain.model.WatchStatusFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainUseCasesTest {

    private val suggestionEngine = SmartSuggestionEngine()
    private val filterUseCase = FilterMoviesUseCase()

    private fun movie(
        id: String,
        title: String,
        year: Int = 2023,
        ext: String = "MKV",
        genres: List<String> = listOf("Sci-Fi"),
        folder: String = "",
        subs: Int = 1,
        added: Long = 1000L,
    ) = TvMovie(
        id = id,
        title = title,
        year = year,
        ext = ext,
        sizeBytes = 2_000_000_000L,
        sizeDisplay = "2.0 GB",
        folder = folder,
        categoryId = genres.firstOrNull()?.lowercase() ?: "other",
        categoryLabel = genres.firstOrNull() ?: "Other",
        genres = genres,
        addedEpochSec = added,
        posterReady = true,
        posterVersion = 1,
        subtitleCount = subs,
        durationSeconds = 7200.0,
    )

    @Test
    fun `home feed places suggested row first and builds personalized sequel and genre picks`() {
        val now = 1_700_000_000_000L
        val movies = listOf(
            movie("m1", "Dune Part 1", year = 2021, genres = listOf("Sci-Fi", "Adventure"), folder = "Dune", added = 100),
            movie("m2", "Dune Part 2", year = 2024, genres = listOf("Sci-Fi", "Adventure"), folder = "Dune", added = 200),
            movie("m3", "Arrival", year = 2016, genres = listOf("Sci-Fi"), added = 150),
            movie("m4", "Paddington", year = 2014, genres = listOf("Comedy"), added = 300),
            movie("m5", "Interstellar", year = 2014, genres = listOf("Sci-Fi"), added = 180),
        )
        val progress = mapOf(
            "m1" to WatchProgress("m1", 0.0, 7200.0, watched = true, updatedAtMs = now - 3600_000L),
            "m5" to WatchProgress("m5", 1800.0, 7200.0, watched = false, updatedAtMs = now - 1800_000L),
        )

        val feed = suggestionEngine.buildHomeFeed(movies, progress, now)
        assertTrue(feed.spotlight.isNotEmpty())
        // Row 0 must always be the Suggested / Top Picks row so Down from Hero lands on Suggested, not Recent
        assertEquals("suggested", feed.rows.first().id)
        assertTrue(feed.rows.any { it.id == "continue" })

        // Dune Part 2 should receive NEXT_EPISODE priority since Dune Part 1 in the same folder was finished
        val dune2Pick = feed.spotlight.firstOrNull { it.movie.id == "m2" }
        assertEquals(SuggestionBadgeKind.NEXT_EPISODE, dune2Pick?.badgeKind)
    }

    @Test
    fun `multi-filter combines genres, eras, formats, watch status, and subtitles`() {
        val movies = listOf(
            movie("a", "Blade Runner 2049", year = 2017, ext = "MKV", genres = listOf("Sci-Fi", "Drama"), subs = 2),
            movie("b", "The Matrix", year = 1999, ext = "MP4", genres = listOf("Sci-Fi", "Action"), subs = 1),
            movie("c", "Mad Max Fury Road", year = 2015, ext = "MKV", genres = listOf("Action"), subs = 0),
            movie("d", "Tenet", year = 2020, ext = "MKV", genres = listOf("Action", "Sci-Fi"), subs = 1),
        )
        val progress = mapOf(
            "a" to WatchProgress("a", 0.0, 7200.0, watched = true, updatedAtMs = 100L),
        )

        val filter = BrowseFilter(
            selectedGenres = setOf("Action"),
            selectedEras = setOf(EraBucket.ERA_2020S, EraBucket.CLASSIC),
            selectedFormats = setOf("MKV", "MP4"),
            watchStatus = WatchStatusFilter.UNWATCHED,
            subtitlesOnly = true,
            sortField = SortField.YEAR,
            sortDirection = SortDirection.DESC,
        )

        val results = filterUseCase.execute(movies, filter, progress)
        assertEquals(listOf("d", "b"), results.map { it.id })
    }

    @Test
    fun `online subtitle SRT parser strips formatting tags and PlayRequest roundtrips audio tracks`() {
        val srt = "\uFEFF1\r\n00:01:02,500 --> 00:01:05,000\r\n<i>Hello</i> {\\an8}world!\r\n\r\n2\r\n00:01:06.000 --> 00:01:08.250\r\nSecond line\r\n"
        val cues = OnlineSubtitleRepositoryImpl.parseLocalSrtOrVtt(srt)
        assertEquals(2, cues.size)
        assertEquals("Hello world!", cues[0].text)
        assertEquals(62.5, cues[0].start, 0.01)

        val req = PlayRequest(
            id = "m1",
            title = "Dune",
            streamUrl = "http://192.168.1.10:8080/media/m1",
            transcodeUrl = "http://192.168.1.10:8080/transcode/m1",
            startSeconds = 42.0,
            durationSeconds = 3600.0,
            subtitles = listOf(SubTrack("English", "en", "http://192.168.1.10:8080/api/subtitle/s1.vtt")),
            audio = listOf(
                AudioInfo(0, "English", "eac3", 6),
                AudioInfo(1, "Japanese", "aac", 2),
            ),
            nextId = "m2",
            nextTitle = "Dune Part 2",
            ffmpeg = true,
            year = 2021,
            ext = "MKV",
            height = 1080,
            askResume = true,
        )
        val parsed = PlayRequest.parse(req.toJsonString())
        assertEquals(2, parsed.audio.size)
        assertEquals("Japanese", parsed.audio[1].label)
        assertEquals("m2", parsed.nextId)
    }
}
