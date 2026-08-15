package coredevices.util.transcription

import kotlin.test.Test
import kotlin.test.assertEquals

class STTLanguageTest {
    @Test
    fun noCodesIsAutomatic() {
        assertEquals(STTLanguage.Automatic, STTLanguage.fromCodes(emptyList()))
        assertEquals(STTLanguage.Automatic, STTLanguage.fromCodes(listOf("", "  ")))
    }

    @Test
    fun firstCodeIsPrimaryAndOrderIsPreserved() {
        val language = STTLanguage.fromCodes(listOf("en", "fr")) as STTLanguage.Specific
        assertEquals("en", language.primary)
        assertEquals(listOf("fr"), language.additional)
        assertEquals(listOf("en", "fr"), language.languageCodes)
    }

    @Test
    fun blanksAndDuplicatesAreDropped() {
        val language = STTLanguage.fromCodes(listOf(" en ", "fr", "en", "")) as STTLanguage.Specific
        assertEquals(listOf("en", "fr"), language.languageCodes)
    }

    @Test
    fun summaryDescribesSelection() {
        val name = { code: String -> mapOf("en" to "English", "fr" to "French").getValue(code) }

        assertEquals("Automatic", spokenLanguageSummary(emptyList(), false, name))
        assertEquals("English", spokenLanguageSummary(listOf("en"), false, name))
        assertEquals("English · also French", spokenLanguageSummary(listOf("en", "fr"), false, name))
    }

    @Test
    fun summaryFlagsModesThatIgnoreExtraLanguages() {
        val name = { code: String -> mapOf("en" to "English", "fr" to "French").getValue(code) }

        assertEquals("English", spokenLanguageSummary(listOf("en"), true, name))
        assertEquals(
            "English · French unused in this speech mode",
            spokenLanguageSummary(listOf("en", "fr"), true, name),
        )
    }
}
