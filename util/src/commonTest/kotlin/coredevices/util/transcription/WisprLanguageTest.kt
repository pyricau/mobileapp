package coredevices.util.transcription

import coredevices.api.WisprJson
import coredevices.api.WisprTranscribeRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WisprLanguageTest {
    @Test
    fun automaticOmitsTheLanguageField() {
        assertNull(STTLanguage.Automatic.toWisprLanguages())

        val encoded = WisprJson.encodeToString(
            WisprTranscribeRequest(audio = "", language = STTLanguage.Automatic.toWisprLanguages())
        )
        assertTrue("language" !in encoded, encoded)
    }

    @Test
    fun everySelectedLanguageReachesTheWire() {
        val language = STTLanguage.fromCodes(listOf("en", "fr"))
        assertEquals(listOf("en", "fr"), language.toWisprLanguages())

        val encoded = WisprJson.encodeToString(
            WisprTranscribeRequest(audio = "", language = language.toWisprLanguages())
        )
        assertTrue("\"language\":[\"en\",\"fr\"]" in encoded, encoded)
    }

    @Test
    fun singleLanguageStillPinsTranscription() {
        assertEquals(listOf("en"), STTLanguage.fromCodes(listOf("en")).toWisprLanguages())
    }
}
