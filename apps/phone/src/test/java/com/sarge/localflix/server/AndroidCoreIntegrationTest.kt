package com.sarge.localflix.server

import com.sarge.localflix.core.domain.BrandLinks
import com.sarge.localflix.core.domain.LOCALFLIX_VERSION
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidCoreIntegrationTest {
    @Test
    fun versionAndLinksStaySyncedWithCore() {
        assertEquals(LOCALFLIX_VERSION, VERSION)
        assertEquals(BrandLinks.GITHUB, Links.GITHUB)
    }
}

