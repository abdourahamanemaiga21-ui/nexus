package com.nexus.assistant.core.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Météo du zip (weather.ts) : géocodage Open-Meteo + prévision du jour,
 * formatage FR/EN identique. Aucune clé API. IO sur Dispatchers.IO.
 */
data class WeatherReport(
    val where: String,
    val condition: String,
    val temp: Int,
    val feels: Int,
    val humidity: Int,
    val wind: Int,
    val max: Int,
    val min: Int,
    val precip: Int,
)

object WeatherClient {

    private val CODES = mapOf(
        0 to ("ciel dégagé" to "clear sky"),
        1 to ("surtout dégagé" to "mainly clear"),
        2 to ("partiellement nuageux" to "partly cloudy"),
        3 to ("couvert" to "overcast"),
        45 to ("brouillard" to "fog"),
        48 to ("brouillard givrant" to "rime fog"),
        51 to ("bruine légère" to "light drizzle"),
        53 to ("bruine" to "drizzle"),
        55 to ("bruine dense" to "dense drizzle"),
        61 to ("pluie faible" to "light rain"),
        63 to ("pluie" to "rain"),
        65 to ("pluie forte" to "heavy rain"),
        71 to ("neige faible" to "light snow"),
        73 to ("neige" to "snow"),
        75 to ("neige forte" to "heavy snow"),
        80 to ("averses" to "showers"),
        81 to ("averses marquées" to "heavy showers"),
        82 to ("averses violentes" to "violent showers"),
        95 to ("orage" to "thunderstorm"),
        96 to ("orage et grêle" to "thunderstorm with hail"),
        99 to ("orage violent" to "severe thunderstorm"),
    )

    /** Lance une exception si le lieu est introuvable (appelant : message FR/EN). */
    suspend fun fetch(location: String): WeatherReport = withContext(Dispatchers.IO) {
        val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${LocalIntentEngine.enc(location)}&count=1&language=fr"
        val geo = JSONObject(httpGet(geoUrl))
        val results = geo.optJSONArray("results")
        val place = results?.takeIf { it.length() > 0 }?.getJSONObject(0)
            ?: throw IllegalArgumentException("not-found")
        val lat = place.getDouble("latitude")
        val lon = place.getDouble("longitude")
        val where = listOfNotNull(
            place.optString("name").takeIf { it.isNotBlank() },
            place.optString("country").takeIf { it.isNotBlank() },
        ).joinToString(", ")

        val wxUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=1"
        val wx = JSONObject(httpGet(wxUrl))
        val cur = wx.getJSONObject("current")
        val daily = wx.getJSONObject("daily")
        val code = cur.getInt("weather_code")

        WeatherReport(
            where = where,
            condition = CODES[code]?.first ?: "code $code",
            temp = cur.getDouble("temperature_2m").toInt(),
            feels = cur.getDouble("apparent_temperature").toInt(),
            humidity = cur.getInt("relative_humidity_2m"),
            wind = cur.getDouble("wind_speed_10m").toInt(),
            max = daily.getJSONArray("temperature_2m_max").getDouble(0).toInt(),
            min = daily.getJSONArray("temperature_2m_min").getDouble(0).toInt(),
            precip = daily.getJSONArray("precipitation_probability_max").getInt(0),
        )
    }

    /** Format exact du zip (formatWeather). */
    fun format(report: WeatherReport, locale: Locale): String {
        val en = locale == Locale.EN
        val condition = if (en) {
            CODES.entries.firstOrNull { it.value.first == report.condition }?.value?.second
                ?: report.condition
        } else {
            report.condition
        }
        return if (en) {
            "In ${report.where}: $condition, ${report.temp}° (feels like ${report.feels}°). " +
                "Today ${report.min}° to ${report.max}°, wind ${report.wind} km/h, " +
                "humidity ${report.humidity}%, rain ${report.precip}%."
        } else {
            "À ${report.where} : $condition, ${report.temp}° (ressenti ${report.feels}°). " +
                "Aujourd'hui ${report.min}° à ${report.max}°, vent ${report.wind} km/h, " +
                "humidité ${report.humidity}%, pluie ${report.precip}%."
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.requestMethod = "GET"
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}
