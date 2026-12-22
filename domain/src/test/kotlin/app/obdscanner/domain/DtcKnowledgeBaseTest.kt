package app.obdscanner.domain

import app.obdscanner.domain.dtc.DriveAdvice
import app.obdscanner.domain.dtc.DtcCategory
import app.obdscanner.domain.dtc.DtcKnowledgeBase
import app.obdscanner.domain.dtc.DtcSource
import app.obdscanner.domain.dtc.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcKnowledgeBaseTest {
    private val kb = DtcKnowledgeBase.loadFromResources()

    @Test fun loadsBothDatabases() {
        assertTrue(kb.curatedCount >= 150)
        assertTrue(kb.titleCount > 9000)
    }

    @Test fun curatedEnglishAndHebrew() {
        val en = kb.lookup("P0171", "en")
        val he = kb.lookup("P0171", "he")
        assertEquals(DtcSource.CURATED, en.source)
        assertEquals(DtcCategory.FUEL_AIR_METERING, en.category)
        assertNotEquals(Severity.UNKNOWN, en.severity)
        assertNotEquals(DriveAdvice.UNKNOWN, en.drive)
        assertNotEquals(en.text!!.title, he.text!!.title)
        assertTrue(he.text!!.title.any { it in '\u0590'..'\u05FF' })
    }

    @Test fun genericWithoutCuratedTextUsesObdexTitle() {
        val info = kb.lookup("P2A00", "en")
        assertEquals(DtcSource.GENERIC_TITLE_ONLY, info.source)
        assertNotNull(info.genericTitleEn)
        assertEquals(Severity.UNKNOWN, info.severity)
    }

    @Test fun manufacturerSpecificIsNeverGuessed() {
        val info = kb.lookup("P1456", "en")
        assertEquals(DtcSource.MANUFACTURER_SPECIFIC, info.source)
        assertNull(info.text)
        assertNull(info.genericTitleEn)
        assertEquals(DtcSource.MANUFACTURER_SPECIFIC, kb.lookup("B1234", "he").source)
        assertEquals(DtcSource.MANUFACTURER_SPECIFIC, kb.lookup("P3000", "en").source)
    }

    @Test fun categories() {
        assertEquals(DtcCategory.IGNITION_MISFIRE, DtcKnowledgeBase.categoryOf("P0301"))
        assertEquals(DtcCategory.INJECTOR_CIRCUIT, DtcKnowledgeBase.categoryOf("P0201"))
        assertEquals(DtcCategory.TRANSMISSION, DtcKnowledgeBase.categoryOf("P0700"))
        assertEquals(DtcCategory.HYBRID, DtcKnowledgeBase.categoryOf("P0A80"))
        assertEquals(DtcCategory.NETWORK, DtcKnowledgeBase.categoryOf("U0100"))
    }

    @Test fun everyCuratedCodeIsGeneric() {
        // Guard against manufacturer codes sneaking into the curated file.
        val json = javaClass.classLoader!!.getResource("dtc/generic_dtc.json")!!.readText()
        val codes = Regex("\"([PCBU][0-9A-F]{4})\"\\s*:").findAll(json).map { it.groupValues[1] }.toList()
        assertTrue(codes.size >= 150)
        for (c in codes) assertEquals(c, DtcSource.CURATED, kb.lookup(c, "en").source)
    }
}
