package com.sarge.localflix.core

import com.sarge.localflix.core.domain.PosterCandidate
import com.sarge.localflix.core.parser.TitleParser
import com.sarge.localflix.core.service.OnlinePosterClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PosterMatchTest {
    @Test fun dropsLanguageTagsOnlyWhenTheyAreTags() {
        assertEquals("Ferdinand", TitleParser.searchTitle("Ferdinand Tagalog"))
        assertEquals("Mission Cross 2", TitleParser.searchTitle("Mission Cross 2 (Tagalog Dubbed)"))
        assertEquals("Johnny English", TitleParser.searchTitle("Johnny English"))
        assertEquals("The Italian Job", TitleParser.searchTitle("The Italian Job"))
        assertEquals("Tagalog", TitleParser.searchTitle("Tagalog"))
    }

    private fun c(label: String) = PosterCandidate("IMDb", label, "t", "f", "")

    @Test fun picksTheSameNameAndPrefersTheYear() {
        val found = listOf(c("Alien Resurrection (1997)"), c("Alien (2003)"), c("Alien (1979)"))
        assertEquals("Alien (1979)", OnlinePosterClient.pickClosest("Alien", 1979, found)?.label)
        assertEquals("Alien (2003)", OnlinePosterClient.pickClosest("Alien", null, found)?.label)
        assertNull(OnlinePosterClient.pickClosest("Below", null, listOf(c("Deep Water (2022)"))))
    }
}
