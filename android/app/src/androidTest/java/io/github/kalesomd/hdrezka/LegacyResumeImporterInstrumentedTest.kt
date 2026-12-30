package io.github.kalesomd.hdrezka

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyResumeImporterInstrumentedTest {
    private val hosts = listOf("hdrezka-home.tv", "hdrezka.ag")

    @Test
    fun parsesValidEntriesPreservingOrderAndFields() {
        val raw = """
            [
              {"url":"https://hdrezka-home.tv/films/action/770-nachalo-2010.html#t:1","title":"Начало","content_id":"770","kind":"films","time":100,"duration":8886,"updated_at":111,"finished":false},
              {"url":"https://hdrezka.ag/series/drama/646-x.html","title":"Во все тяжкие","content_id":"646","kind":"series","season":"1","episode":"2","translator":"5","subtitle":"ru|Русский","time":200,"duration":3000,"updated_at":222,"finished":true}
            ]
        """.trimIndent()
        val plan = LegacyResumeImporter.parse(raw, hosts)
        assertFalse(plan.parseError)
        assertEquals(0, plan.skipped)
        assertEquals(2, plan.entries.size)
        assertEquals("Начало", plan.entries[0].title)
        assertEquals(111L, plan.entries[0].updatedAt)
        assertNull(plan.entries[0].season)
        assertEquals("1", plan.entries[1].season)
        assertEquals("2", plan.entries[1].episode)
        assertEquals("ru|Русский", plan.entries[1].subtitle)
        assertTrue(plan.entries[1].finished)
    }

    @Test
    fun brokenJsonKeepsSourceSemanticsAndDoesNotThrow() {
        val plan = LegacyResumeImporter.parse("{not json", hosts)
        assertTrue(plan.parseError)
        assertTrue(plan.rawPresent)
        assertTrue(plan.entries.isEmpty())
        val missing = LegacyResumeImporter.parse(null, hosts)
        assertFalse(missing.parseError)
        assertFalse(missing.rawPresent)
        val empty = LegacyResumeImporter.parse("[]", hosts)
        assertFalse(empty.parseError)
        assertEquals(0, empty.totalElements)
    }

    @Test
    fun oneCorruptElementDoesNotBlockOthers() {
        val raw = """
            [
              {"url":"javascript:alert(1)","title":"bad"},
              "not-an-object",
              {"url":"https://evil.example/films/1-x.html","title":"evil"},
              {"url":"https://hdrezka-home.tv/films/action/770-nachalo-2010.html","title":"Начало","time":100,"duration":0}
            ]
        """.trimIndent()
        val plan = LegacyResumeImporter.parse(raw, hosts)
        assertFalse(plan.parseError)
        assertEquals(3, plan.skipped)
        assertEquals(1, plan.entries.size)
        assertEquals("Начало", plan.entries[0].title)
    }

    @Test
    fun incompleteFieldsUseDefaultsWithoutCrash() {
        val raw = """[{"url":"https://hdrezka-home.tv/films/770-x.html","time":-5},{"url":"https://hdrezka-home.tv/films/771-y.html"}]"""
        val plan = LegacyResumeImporter.parse(raw, hosts)
        assertEquals(1, plan.skipped)
        assertEquals(1, plan.entries.size)
        assertEquals("771", plan.entries[0].path.substringAfterLast('/').substringBefore('-'))
        assertEquals("", plan.entries[0].title)
        assertEquals(0L, plan.entries[0].updatedAt)
    }
}
