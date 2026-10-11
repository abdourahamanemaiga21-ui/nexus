package com.nexus.assistant.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherFormatTest {

    private val report = WeatherReport(
        where = "Dakar, Senegal",
        condition = "partiellement nuageux",
        temp = 28,
        feels = 31,
        humidity = 74,
        wind = 18,
        max = 30,
        min = 24,
        precip = 20,
    )

    @Test
    fun `format fr - structure exacte du zip`() {
        val text = WeatherClient.format(report, Locale.FR)
        assertTrue(text.startsWith("À Dakar, Senegal : partiellement nuageux, 28° (ressenti 31°)."))
        assertTrue(text.contains("Aujourd'hui 24° à 30°"))
        assertTrue(text.contains("vent 18 km/h"))
        assertTrue(text.contains("humidité 74%"))
        assertTrue(text.contains("pluie 20%"))
    }

    @Test
    fun `format en - condition traduite`() {
        val text = WeatherClient.format(report, Locale.EN)
        assertTrue(text.startsWith("In Dakar, Senegal: partly cloudy, 28° (feels like 31°)."))
        assertTrue(text.contains("Today 24° to 30°"))
        assertTrue(text.contains("wind 18 km/h"))
        assertTrue(text.contains("humidity 74%"))
        assertTrue(text.contains("rain 20%"))
    }

    @Test
    fun `format en - code inconnu retombe sur le code`() {
        val odd = report.copy(condition = "code 42")
        val text = WeatherClient.format(odd, Locale.EN)
        assertTrue(text.contains("code 42"))
    }
}
