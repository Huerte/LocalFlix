package com.sarge.localflix.core

import com.sarge.localflix.core.service.OnlineSubtitleClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class OnlineSubtitleClientTest {
    @Test fun noKeysMeansNotConfigured() = assertFalse(OnlineSubtitleClient("", "").isConfigured)

    @Test fun refusesAnIdThatIsNotANumber() {
        assertThrows(IllegalArgumentException::class.java) { OnlineSubtitleClient("k", "k").download("SubSource", "1/../2", "x", "en") }
    }

    @Test fun fileNamesStayInsideTheFolder() {
        assertEquals("evil.en.srt", OnlineSubtitleClient.safeName("../../evil.srt", "en"))
        assertEquals("My Movie.en.srt", OnlineSubtitleClient.safeName("My Movie.en", "en"))
    }
}
