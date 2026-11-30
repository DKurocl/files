package ua.olex.files

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun timeLeftReadsNaturally() {
        val cases = mapOf(0L to "1 s left", 1L to "1 s left", 40L to "40 s left", 59L to "59 s left", 60L to "1 min left", 89L to "1 min left", 90L to "2 min left", 3599L to "60 min left", 3600L to "1 h 0 min left", 4800L to "1 h 20 min left", 36_000L to "10 h 0 min left")
        for ((seconds, text) in cases) assertEquals("$seconds s", text, etaText(seconds))
    }
}
