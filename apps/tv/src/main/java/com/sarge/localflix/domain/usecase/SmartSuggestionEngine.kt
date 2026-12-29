package com.sarge.localflix.domain.usecase

import com.sarge.localflix.domain.model.HomeFeed
import com.sarge.localflix.domain.model.HomeRow
import com.sarge.localflix.domain.model.SuggestedMovie
import com.sarge.localflix.domain.model.SuggestionBadgeKind
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Computes personalized Netflix-style recommendations, match percentages, and home rows
 * purely from local watch behavior, library metadata, and franchise/folder continuity.
 */
class SmartSuggestionEngine {

    private data class TasteProfile(
        val genreWeights: Map<String, Double>,
        val folderNextTargets: Map<String, TvMovie>,
        val stemWeights: Map<String, Double>,
        val anchorMovie: TvMovie?,
        val hasHistory: Boolean,
    )

    fun buildHomeFeed(
        movies: List<TvMovie>,
        progressMap: Map<String, WatchProgress>,
        nowMs: Long = System.currentTimeMillis(),
    ): HomeFeed {
        if (movies.isEmpty()) return HomeFeed(emptyList(), emptyList())

        val movieById = movies.associateBy { it.id }
        val profile = buildTasteProfile(movies, progressMap, nowMs)

        // Computed once: doing this per movie made large libraries stutter.
        val addedRange = movies.minOf { it.addedEpochSec } to movies.maxOf { it.addedEpochSec }
        val scoredCandidates = movies.map { movie ->
            scoreCandidate(movie, progressMap[movie.id], profile, addedRange)
        }
        val diversified = diversifySuggestions(scoredCandidates, maxItems = 16)
        val suggestionMeta = diversified.associateBy { it.movie.id }

        // Spotlight takes top 5 distinct picks (prioritizing poster-ready items when available)
        val posterReadyPicks = diversified.filter { it.movie.posterReady }
        val spotlight = (if (posterReadyPicks.size >= 3) posterReadyPicks else diversified).take(5)

        val rows = ArrayList<HomeRow>()

        // Row 1: Always "Top Picks for You" / "Suggested" directly beneath Hero Spotlight
        val suggestedMovies = diversified.map { it.movie }
        if (suggestedMovies.isNotEmpty()) {
            rows.add(
                HomeRow(
                    id = "suggested",
                    title = if (profile.hasHistory) "Top Picks for You" else "Suggested",
                    movies = suggestedMovies,
                    suggestionMeta = suggestionMeta,
                )
            )
        }

        // Row 2: Continue Watching (most recently active first)
        val continueMovies = progressMap.values
            .filter { it.isResumable && movieById.containsKey(it.movieId) }
            .sortedByDescending { it.updatedAtMs }
            .mapNotNull { movieById[it.movieId] }
        if (continueMovies.isNotEmpty()) {
            rows.add(HomeRow(id = "continue", title = "Continue Watching", movies = continueMovies))
        }

        // Row 3: Dynamic "Because You Watched <Title>" when a strong anchor exists
        val anchor = profile.anchorMovie
        if (anchor != null) {
            val related = moreLikeThis(anchor, movies, progressMap, limit = 12)
            if (related.size >= 3) {
                rows.add(
                    HomeRow(
                        id = "because_${anchor.id}",
                        title = "Because You Watched ${anchor.title}",
                        movies = related,
                    )
                )
            }
        }

        // Row 4: Recently Added
        val recent = movies.sortedByDescending { it.addedEpochSec }.take(18)
        rows.add(HomeRow(id = "recent", title = "Recently Added", movies = recent))

        // Rows 5+: Genre / Category collections sorted by library prominence and user affinity
        val byGenre = LinkedHashMap<String, MutableList<TvMovie>>()
        for (movie in movies) {
            val labels = movie.allGenres.ifEmpty {
                if (movie.categoryLabel.isNotBlank()) listOf(movie.categoryLabel) else emptyList()
            }
            for (g in labels.take(2)) {
                byGenre.getOrPut(g) { ArrayList() }.add(movie)
            }
        }
        val genreEntries = byGenre.entries
            .filter { it.value.size >= 2 || byGenre.size == 1 }
            .sortedByDescending { (genre, list) ->
                val affinity = profile.genreWeights[genre.lowercase(Locale.ROOT)] ?: 0.0
                list.size + affinity * 4.0
            }
            .take(12)

        for ((genre, list) in genreEntries) {
            val sortedGenreList = list.sortedWith(
                compareByDescending<TvMovie> { it.year ?: 0 }.thenBy { sortTitleKey(it.title) }
            ).take(18)
            rows.add(HomeRow(id = "genre_${genre.lowercase(Locale.ROOT)}", title = genre, movies = sortedGenreList))
        }

        return HomeFeed(spotlight = spotlight, rows = rows)
    }

    fun moreLikeThis(
        target: TvMovie,
        allMovies: List<TvMovie>,
        progressMap: Map<String, WatchProgress>,
        limit: Int = 6,
    ): List<TvMovie> {
        val targetGenres = target.allGenres.map { it.lowercase(Locale.ROOT) }.toSet()
        val targetStem = franchiseStem(target.title)
        val targetYear = target.year

        return allMovies
            .asSequence()
            .filter { it.id != target.id }
            .map { candidate ->
                var score = 0.0
                val candGenres = candidate.allGenres.map { it.lowercase(Locale.ROOT) }.toSet()
                val sharedGenres = targetGenres.intersect(candGenres).size
                score += sharedGenres * 24.0
                if (target.folder.isNotEmpty() && candidate.folder == target.folder) score += 32.0
                if (targetStem.length >= 4 && franchiseStem(candidate.title) == targetStem) score += 36.0
                if (candidate.categoryId == target.categoryId && target.categoryId != "other") score += 14.0
                if (targetYear != null && candidate.year != null) {
                    val yearGap = kotlin.math.abs(targetYear - candidate.year)
                    if (yearGap <= 5) score += (6 - yearGap) * 2.0
                }
                if (progressMap[candidate.id]?.watched == true) score -= 18.0
                if (candidate.posterReady) score += 4.0
                candidate to score
            }
            .filter { it.second > 8.0 }
            .sortedWith(compareByDescending<Pair<TvMovie, Double>> { it.second }.thenByDescending { it.first.addedEpochSec })
            .map { it.first }
            .take(limit)
            .toList()
    }

    private fun buildTasteProfile(
        movies: List<TvMovie>,
        progressMap: Map<String, WatchProgress>,
        nowMs: Long,
    ): TasteProfile {
        val movieById = movies.associateBy { it.id }
        val genreWeights = HashMap<String, Double>()
        val stemWeights = HashMap<String, Double>()
        val folderNextTargets = HashMap<String, TvMovie>()

        val engaged = progressMap.values
            .mapNotNull { prog ->
                val movie = movieById[prog.movieId] ?: return@mapNotNull null
                val ratio = if (prog.durationSeconds > 0) prog.positionSeconds / prog.durationSeconds else 0.0
                if (!prog.watched && ratio < 0.15 && prog.positionSeconds < 180.0) return@mapNotNull null
                movie to prog
            }
            .sortedByDescending { it.second.updatedAtMs }

        for ((movie, prog) in engaged) {
            val ageDays = ((nowMs - prog.updatedAtMs).coerceAtLeast(0L)) / 86_400_000.0
            val decay = exp(-ageDays / 30.0)
            val completionWeight = if (prog.watched) 1.4 else 0.9
            val w = decay * completionWeight

            for (g in movie.allGenres) {
                val key = g.lowercase(Locale.ROOT)
                genreWeights[key] = (genreWeights[key] ?: 0.0) + w
            }
            val stem = franchiseStem(movie.title)
            if (stem.length >= 4) {
                stemWeights[stem] = (stemWeights[stem] ?: 0.0) + w
            }
            if (prog.watched && movie.folder.isNotEmpty() && !folderNextTargets.containsKey(movie.folder)) {
                val siblings = movies.filter { it.folder == movie.folder }
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
                val idx = siblings.indexOfFirst { it.id == movie.id }
                val nextUnwatched = siblings.drop(idx + 1).firstOrNull { sib ->
                    progressMap[sib.id]?.watched != true
                }
                if (nextUnwatched != null) {
                    folderNextTargets[movie.folder] = nextUnwatched
                }
            }
        }

        val anchor = engaged.firstOrNull { it.second.watched }?.first ?: engaged.firstOrNull()?.first
        return TasteProfile(
            genreWeights = genreWeights,
            folderNextTargets = folderNextTargets,
            stemWeights = stemWeights,
            anchorMovie = anchor,
            hasHistory = engaged.isNotEmpty(),
        )
    }

    private fun scoreCandidate(
        movie: TvMovie,
        progress: WatchProgress?,
        profile: TasteProfile,
        addedRange: Pair<Long, Long>,
    ): Pair<SuggestedMovie, Double> {
        val (minAdded, maxAdded) = addedRange
        val freshness = if (maxAdded > minAdded) {
            ((movie.addedEpochSec - minAdded).toDouble() / (maxAdded - minAdded)).coerceIn(0.0, 1.0)
        } else {
            1.0
        }

        var rawScore = freshness * 22.0
        if (movie.posterReady) rawScore += 10.0
        if (movie.subtitleCount > 0) rawScore += 5.0
        if ((movie.year ?: 0) >= 2018) rawScore += 4.0

        val maxGenreWeight = profile.genreWeights.values.maxOrNull() ?: 1.0
        val genreAffinity = movie.allGenres
            .map { (profile.genreWeights[it.lowercase(Locale.ROOT)] ?: 0.0) / maxGenreWeight }
            .maxOrNull() ?: 0.0
        rawScore += genreAffinity * 34.0

        val stem = franchiseStem(movie.title)
        val hasFranchiseMatch = stem.length >= 4 && (profile.stemWeights[stem] ?: 0.0) > 0.0
        if (hasFranchiseMatch) rawScore += 24.0

        val isNextInFolder = movie.folder.isNotEmpty() && profile.folderNextTargets[movie.folder]?.id == movie.id
        if (isNextInFolder) rawScore += 42.0

        val isResumable = progress?.isResumable == true
        if (isResumable) rawScore += 48.0
        if (progress?.watched == true) rawScore -= 65.0

        val matchPct = (76.0 + (rawScore.coerceIn(0.0, 95.0) / 95.0) * 23.0).roundToInt().coerceIn(74, 99)

        val (badgeText, badgeKind, reasonTag) = when {
            isResumable -> Triple("Resume", SuggestionBadgeKind.RESUME, "Continue Watching")
            isNextInFolder -> Triple("Next Up", SuggestionBadgeKind.NEXT_EPISODE, "Next in Series")
            profile.hasHistory && (genreAffinity >= 0.35 || hasFranchiseMatch) ->
                Triple("$matchPct% Match", SuggestionBadgeKind.MATCH, movie.allGenres.firstOrNull() ?: "Top Pick")
            freshness >= 0.78 -> Triple("New", SuggestionBadgeKind.NEW_RELEASE, "Recently Added")
            else -> Triple("$matchPct% Match", SuggestionBadgeKind.MATCH, movie.allGenres.firstOrNull() ?: "Featured")
        }

        return SuggestedMovie(
            movie = movie,
            matchPercent = matchPct,
            badgeText = badgeText,
            badgeKind = badgeKind,
            reasonTag = reasonTag,
        ) to rawScore
    }

    /** Maximal Marginal Relevance re-ranking so one folder or genre does not monopolize top slots. */
    private fun diversifySuggestions(
        candidates: List<Pair<SuggestedMovie, Double>>,
        maxItems: Int,
    ): List<SuggestedMovie> {
        val pool = candidates.sortedByDescending { it.second }.toMutableList()
        val chosen = ArrayList<SuggestedMovie>(minOf(maxItems, pool.size))
        val folderCounts = HashMap<String, Int>()
        val genreCounts = HashMap<String, Int>()

        while (chosen.size < maxItems && pool.isNotEmpty()) {
            var bestIdx = 0
            var bestAdjusted = Double.NEGATIVE_INFINITY
            val scanLimit = minOf(pool.size, 28)
            for (i in 0 until scanLimit) {
                val (cand, baseScore) = pool[i]
                val m = cand.movie
                var penalty = 0.0
                if (m.folder.isNotEmpty()) {
                    penalty += (folderCounts[m.folder] ?: 0) * 26.0
                }
                val primaryGenre = m.allGenres.firstOrNull()?.lowercase(Locale.ROOT)
                if (primaryGenre != null) {
                    penalty += (genreCounts[primaryGenre] ?: 0) * 7.0
                }
                val adj = baseScore - penalty
                if (adj > bestAdjusted) {
                    bestAdjusted = adj
                    bestIdx = i
                }
            }
            val picked = pool.removeAt(bestIdx).first
            chosen.add(picked)
            if (picked.movie.folder.isNotEmpty()) {
                folderCounts[picked.movie.folder] = (folderCounts[picked.movie.folder] ?: 0) + 1
            }
            picked.movie.allGenres.firstOrNull()?.lowercase(Locale.ROOT)?.let { g ->
                genreCounts[g] = (genreCounts[g] ?: 0) + 1
            }
        }
        return chosen
    }

    companion object {
        private val LEADING_ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)
        private val PART_SUFFIX = Regex("\\b(part|chapter|vol|volume|episode|ep|season)\\s*\\d+.*$")
        private val TRAILING_NUMBER = Regex("\\s+\\d+$")
        private val NON_WORD = Regex("[^a-z0-9 ]")
        private val SPACES = Regex("\\s+")

        fun sortTitleKey(title: String): String =
            title.replace(LEADING_ARTICLE, "")
                .lowercase(Locale.ROOT)

        private fun franchiseStem(title: String): String {
            val cleaned = title.lowercase(Locale.ROOT)
                .replace(PART_SUFFIX, "")
                .replace(TRAILING_NUMBER, "")
                .replace(NON_WORD, " ")
                .trim()
            return cleaned.split(SPACES).take(2).joinToString(" ")
        }
    }
}

