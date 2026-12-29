package com.sarge.localflix.domain.usecase

import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.EraBucket
import com.sarge.localflix.domain.model.SortDirection
import com.sarge.localflix.domain.model.SortField
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.domain.model.WatchStatusFilter
import java.util.Locale

data class AvailableFacets(
    val genres: List<Pair<String, Int>>,
    val eras: List<Pair<EraBucket, Int>>,
    val formats: List<Pair<String, Int>>,
)

class FilterMoviesUseCase {

    fun execute(
        movies: List<TvMovie>,
        filter: BrowseFilter,
        progressMap: Map<String, WatchProgress>,
    ): List<TvMovie> {
        if (movies.isEmpty()) return emptyList()

        val queryTokens = tokenize(filter.query)
        val genreFilterLower = filter.selectedGenres.map { it.lowercase(Locale.ROOT) }.toSet()
        val formatFilterUpper = filter.selectedFormats.map { it.uppercase(Locale.ROOT) }.toSet()

        val matched = ArrayList<Pair<TvMovie, Int>>(movies.size)
        for (movie in movies) {
            if (filter.subtitlesOnly && movie.subtitleCount <= 0) continue

            if (genreFilterLower.isNotEmpty()) {
                val movieGenres = movie.allGenres.map { it.lowercase(Locale.ROOT) }
                val catMatch = movie.categoryLabel.lowercase(Locale.ROOT) in genreFilterLower
                if (!catMatch && movieGenres.none { it in genreFilterLower }) continue
            }

            if (filter.selectedEras.isNotEmpty()) {
                if (filter.selectedEras.none { it.matches(movie.year) }) continue
            }

            if (formatFilterUpper.isNotEmpty()) {
                if (movie.ext.uppercase(Locale.ROOT) !in formatFilterUpper) continue
            }

            val prog = progressMap[movie.id]
            when (filter.watchStatus) {
                WatchStatusFilter.ALL -> Unit
                WatchStatusFilter.UNWATCHED -> if (prog?.watched == true || prog?.isResumable == true) continue
                WatchStatusFilter.IN_PROGRESS -> if (prog?.isResumable != true) continue
                WatchStatusFilter.WATCHED -> if (prog?.watched != true) continue
            }

            val qScore = if (queryTokens.isEmpty()) 1 else scoreQuery(movie, queryTokens)
            if (qScore <= 0) continue
            matched.add(movie to qScore)
        }

        if (queryTokens.isNotEmpty()) {
            return matched.sortedWith(
                compareByDescending<Pair<TvMovie, Int>> { it.second }
                    .thenByDescending { it.first.addedEpochSec }
            ).map { it.first }
        }

        val comparator = when (filter.sortField) {
            SortField.TITLE -> compareBy<TvMovie> { SmartSuggestionEngine.sortTitleKey(it.title) }
            SortField.ADDED -> compareBy<TvMovie> { it.addedEpochSec }.thenBy { SmartSuggestionEngine.sortTitleKey(it.title) }
            SortField.YEAR -> compareBy<TvMovie> { it.year ?: 0 }.thenBy { SmartSuggestionEngine.sortTitleKey(it.title) }
            SortField.SIZE -> compareBy<TvMovie> { it.sizeBytes }
        }

        val sorted = matched.map { it.first }.sortedWith(comparator)
        return if (filter.sortDirection == SortDirection.DESC) sorted.asReversed() else sorted
    }

    fun extractFacets(movies: List<TvMovie>): AvailableFacets {
        val genreCounts = HashMap<String, Int>()
        val eraCounts = HashMap<EraBucket, Int>()
        val formatCounts = HashMap<String, Int>()

        for (movie in movies) {
            val labels = movie.allGenres
            for (g in labels) {
                genreCounts[g] = (genreCounts[g] ?: 0) + 1
            }
            for (era in EraBucket.values()) {
                if (era.matches(movie.year)) {
                    eraCounts[era] = (eraCounts[era] ?: 0) + 1
                }
            }
            val fmt = movie.ext.uppercase(Locale.ROOT)
            if (fmt.isNotEmpty()) {
                formatCounts[fmt] = (formatCounts[fmt] ?: 0) + 1
            }
        }

        val sortedGenres = genreCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
        val sortedEras = EraBucket.values()
            .mapNotNull { era -> eraCounts[era]?.takeIf { it > 0 }?.let { era to it } }
        val sortedFormats = formatCounts.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }

        return AvailableFacets(
            genres = sortedGenres,
            eras = sortedEras,
            formats = sortedFormats,
        )
    }

    private fun scoreQuery(movie: TvMovie, queryTokens: List<String>): Int {
        val titleNorm = normalizeText(movie.title)
        val haystackTokens = tokenize(
            buildString {
                append(movie.title).append(' ')
                if (movie.year != null) append(movie.year).append(' ')
                append(movie.folder).append(' ')
                append(movie.allGenres.joinToString(" ")).append(' ')
                append(movie.ext)
            }
        )
        var score = 0
        for (q in queryTokens) {
            when {
                titleNorm == q -> score += 8
                haystackTokens.any { it == q } -> score += 5
                haystackTokens.any { it.startsWith(q) } -> score += 3
                titleNorm.contains(q) -> score += 2
                else -> return 0
            }
        }
        return score
    }

    companion object {
        private val NON_ALNUM = Regex("[^a-z0-9]+")
        private val SPACES = Regex("\\s+")

        private fun normalizeText(raw: String): String =
            raw.lowercase(Locale.ROOT)
                .replace("'", "")
                .replace(NON_ALNUM, " ")
                .trim()

        private fun tokenize(raw: String): List<String> =
            normalizeText(raw).split(SPACES).filter { it.isNotEmpty() }
    }
}

