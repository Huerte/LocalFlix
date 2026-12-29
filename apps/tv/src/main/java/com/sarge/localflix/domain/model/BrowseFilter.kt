package com.sarge.localflix.domain.model

enum class SortField(val label: String) {
    ADDED("Newest"),
    TITLE("A-Z"),
    YEAR("Year"),
    SIZE("Size"),
}

enum class SortDirection {
    ASC,
    DESC,
}

enum class WatchStatusFilter(val label: String) {
    ALL("All"),
    UNWATCHED("Unwatched"),
    IN_PROGRESS("In Progress"),
    WATCHED("Watched"),
}

enum class EraBucket(val id: String, val label: String) {
    ERA_2020S("2020s", "2020s"),
    ERA_2010S("2010s", "2010s"),
    ERA_2000S("2000s", "2000s"),
    CLASSIC("classic", "Pre-2000"),
    ;

    fun matches(year: Int?): Boolean {
        if (year == null || year <= 0) return false
        return when (this) {
            ERA_2020S -> year >= 2020
            ERA_2010S -> year in 2010..2019
            ERA_2000S -> year in 2000..2009
            CLASSIC -> year < 2000
        }
    }
}

data class BrowseFilter(
    val query: String = "",
    val selectedGenres: Set<String> = emptySet(),
    val selectedEras: Set<EraBucket> = emptySet(),
    val selectedFormats: Set<String> = emptySet(),
    val watchStatus: WatchStatusFilter = WatchStatusFilter.ALL,
    val subtitlesOnly: Boolean = false,
    val sortField: SortField = SortField.ADDED,
    val sortDirection: SortDirection = SortDirection.DESC,
) {
    val activeFilterCount: Int
        get() {
            var count = 0
            if (selectedGenres.isNotEmpty()) count++
            if (selectedEras.isNotEmpty()) count++
            if (selectedFormats.isNotEmpty()) count++
            if (watchStatus != WatchStatusFilter.ALL) count++
            if (subtitlesOnly) count++
            return count
        }

    val hasActiveFilters: Boolean
        get() = activeFilterCount > 0 || query.isNotBlank()
}

