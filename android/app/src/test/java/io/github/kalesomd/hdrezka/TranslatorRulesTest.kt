package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslatorRulesTest {

    private fun opt(id: String, label: String, active: Boolean = false) =
        TranslatorRules.Option(id, label, active)

    @Test
    fun normalizationCollapsesOnlyInsignificantWhitespaceAndDoesNotMatchPartials() {
        assertEquals("гоблин (реж. версия)", TranslatorRules.normalizeLabel("  Гоблин   (реж.\nверсия) "))
        assertEquals(
            "гоблин (реж. версия)",
            TranslatorRules.normalizeLabel("Гоблин\u00A0(реж.   версия)"),
        )
        assertEquals("Гоблин (реж. версия)", TranslatorRules.readableLabel("  Гоблин   (реж.\nверсия) "))
        assertFalse(TranslatorRules.sameVariant("80", "Гоблин", "80", "Гоблин (реж. версия)"))
        assertFalse(TranslatorRules.sameVariant("80", "Гоблин", "80", "Гоблин (реж.)"))
        assertTrue(TranslatorRules.sameVariant("80", " Гоблин   (реж.\nверсия) ", "80", "Гоблин (реж. версия)"))
        assertFalse(TranslatorRules.sameVariant("80", "Гоблин", "81", "Гоблин"))
    }

    @Test
    fun resolutionUsesIdAndLabelPairAndHandlesDuplicateIds() {
        val options = listOf(
            opt("80", "Гоблин", active = true),
            opt("80", "Гоблин (реж. версия)"),
            opt("56", "Дубляж"),
        )
        val first = TranslatorRules.resolve("80", "Гоблин", options)
        assertEquals(TranslatorRules.MatchKind.EXACT_PAIR, first.kind)
        assertEquals("Гоблин", first.option?.label)
        val second = TranslatorRules.resolve("80", " Гоблин   (реж. версия) ", options)
        assertEquals(TranslatorRules.MatchKind.EXACT_PAIR, second.kind)
        assertEquals("Гоблин (реж. версия)", second.option?.label)
        assertFalse(second.option?.active == true)

        // Другой вариант с тем же ID не считается совпадением отсутствующего.
        val missing = TranslatorRules.resolve("80", "Гоблин (реж. версия) отсутствует", options)
        assertEquals(TranslatorRules.MatchKind.MISSING, missing.kind)
        assertNull(missing.option)

        // Частичное имя не допускается.
        val partial = TranslatorRules.resolve("80", "Гоблин (реж.", options)
        assertEquals(TranslatorRules.MatchKind.MISSING, partial.kind)

        // Старые записи с пустым названием: только уникальный ID.
        val unique = TranslatorRules.resolve("56", "", options)
        assertEquals(TranslatorRules.MatchKind.LEGACY_UNIQUE_ID, unique.kind)
        assertEquals("Дубляж", unique.option?.label)
        val ambiguous = TranslatorRules.resolve("80", "", options)
        assertEquals(TranslatorRules.MatchKind.AMBIGUOUS, ambiguous.kind)
        assertNull(ambiguous.option)
    }

    @Test
    fun confirmationRequiresSamePairAndSafeLegacyConfirmation() {
        assertTrue(TranslatorRules.confirmsSelection("80", "Гоблин (реж. версия)", "80", " Гоблин   (реж. версия) "))
        assertFalse(TranslatorRules.confirmsSelection("80", "Гоблин (реж. версия)", "80", "Гоблин"))
        assertFalse(TranslatorRules.confirmsSelection("80", "Гоблин", "81", "Гоблин"))
        assertFalse(TranslatorRules.confirmsSelection("80", "Гоблин", "80", ""))
        assertTrue(TranslatorRules.confirmsSelection("80", "", "80", "Гоблин"))
        assertFalse(TranslatorRules.confirmsSelection("80", "", "80", ""))
    }
}
