package coredevices.util

import coredevices.util.transcription.STTLanguage
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreConfigTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun explicitWeatherUnitsSurvivesRoundTrip() {
        WeatherUnit.entries.forEach { unit ->
            val encoded = json.encodeToString(CoreConfig(weatherUnits = unit))
            val decoded = json.decodeFromString<CoreConfig>(encoded)
            assertEquals(unit, decoded.weatherUnits)
            assertEquals(unit, decoded.resolvedWeatherUnits)
        }
    }

    @Test
    fun unsetWeatherUnitsFallsBackToDeviceDefault() {
        val decoded = json.decodeFromString<CoreConfig>("{}")
        assertEquals(null, decoded.weatherUnits)
        assertEquals(deviceDefaultWeatherUnit(), decoded.resolvedWeatherUnits)
    }

    @Test
    fun preMultiSelectLanguageIsStillHonoured() {
        val decoded = json.decodeFromString<STTConfig>("""{"spokenLanguage":"fr"}""")
        assertEquals(listOf("fr"), decoded.languages)
        assertEquals(STTLanguage.Specific("fr"), decoded.language)
    }

    @Test
    fun multiSelectLanguagesTakePrecedenceOverTheLegacyField() {
        val decoded = json.decodeFromString<STTConfig>(
            """{"spokenLanguage":"ru","spokenLanguages":["en","fr"]}"""
        )
        assertEquals(listOf("en", "fr"), decoded.languages)
        assertEquals(STTLanguage.Specific("en", listOf("fr")), decoded.language)
    }

    @Test
    fun noLanguagesMeansAutomatic() {
        val decoded = json.decodeFromString<STTConfig>("{}")
        assertEquals(emptyList(), decoded.languages)
        assertEquals(STTLanguage.Automatic, decoded.language)
    }

    @Test
    fun withLanguagesClearsTheLegacyField() {
        val updated = STTConfig(spokenLanguage = "ru").withLanguages(listOf("en", "fr"))
        assertEquals(null, updated.spokenLanguage)
        assertEquals(listOf("en", "fr"), updated.languages)
    }

    @Test
    fun withLanguagesRoundTripsThroughStorage() {
        val encoded = json.encodeToString(STTConfig().withLanguages(listOf("en", "fr")))
        assertEquals(listOf("en", "fr"), json.decodeFromString<STTConfig>(encoded).languages)
    }
}
