package com.sarge.localflix.server

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Checks the Kotlin parser against the same examples the Python parser is checked against. */
class TitleParserTest {
    @Test
    fun matchesSharedCases() {
        val file = File("../../server/tests/title_cases.json")
        val cases = JSONArray(file.readText(Charsets.UTF_8))
        val failures = ArrayList<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val want = c.getString("title") to (if (c.isNull("year")) null else c.getInt("year"))
            val got = TitleParser.parse(c.getString("in"))
            if (got != want) failures += "${c.getString("in")}: expected $want but got $got"
        }
        assertEquals("Mismatches:\n" + failures.joinToString("\n"), 0, failures.size)
        println("checked ${cases.length()} cases")
    }
}
