package com.sarge.localflix.desktop

import com.sarge.localflix.desktop.platform.TvPresenceMonitor
import org.junit.Assert.assertEquals
import org.junit.Test

class TvPresenceMonitorTest {
    @Test
    fun normalizesMacAddresses() {
        assertEquals("aa-bb-cc-dd-ee-ff", TvPresenceMonitor.normalizeMac("AA:BB:CC:DD:EE:FF"))
        assertEquals("", TvPresenceMonitor.normalizeMac("not-a-mac"))
    }

    @Test
    fun parsesSsidsIgnoringBssid() {
        val sample = """
            Interface name : Wi-Fi
                SSID                   : MyHomeWiFi
                BSSID                  : 11:22:33:44:55:66
        """.trimIndent()
        assertEquals(listOf("MyHomeWiFi"), TvPresenceMonitor.parseSsids(sample))
    }

    @Test
    fun parsesArpFilteringBroadcastAndMulticast() {
        val sample = """
            Interface: 192.168.1.10 --- 0xc
              Internet Address      Physical Address      Type
              192.168.1.1           a0-b1-c2-d3-e4-f5     dynamic
              192.168.1.55          12-34-56-78-9a-bc     dynamic
              192.168.1.255         ff-ff-ff-ff-ff-ff     static
              224.0.0.22            01-00-5e-00-00-16     static
        """.trimIndent()
        val parsed = TvPresenceMonitor.parseArp(sample)
        assertEquals(mapOf("192.168.1.1" to "a0-b1-c2-d3-e4-f5", "192.168.1.55" to "12-34-56-78-9a-bc"), parsed)
    }

    @Test
    fun picksLowestMetricDefaultRoute() {
        val sample = """
            Active Routes:
            Network Destination        Netmask          Gateway       Interface  Metric
                      0.0.0.0          0.0.0.0      192.168.2.1     192.168.2.99     50
                      0.0.0.0          0.0.0.0      192.168.1.1     192.168.1.20     25
        """.trimIndent()
        assertEquals("192.168.1.1" to "192.168.1.20", TvPresenceMonitor.parseDefaultRoute(sample))
    }
}

