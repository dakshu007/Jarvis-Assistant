package com.jarvis.core.network

import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class WeatherSnapshot(
    val city: String,
    val temperatureCelsius: Double,
    val condition: String,
    val windKmh: Double,
    val highCelsius: Double?,
    val lowCelsius: Double?
)

@Singleton
class WeatherService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun fetchCurrentWeather(city: String, lat: Double, lon: Double): Result<WeatherSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code,wind_speed_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min&timezone=auto"
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) throw HttpStatusException(res.code, "Weather unavailable")
                    val root = json.parseToJsonElement(res.body.string()).jsonObject
                    val current = root["current"]?.jsonObject ?: error("Missing current weather block")
                    val temp = current["temperature_2m"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
                    val code = current["weather_code"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val wind = current["wind_speed_10m"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
                    val daily = root["daily"]?.jsonObject
                    val high = daily?.get("temperature_2m_max")?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.toDoubleOrNull()
                    val low = daily?.get("temperature_2m_min")?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.toDoubleOrNull()

                    WeatherSnapshot(
                        city = city,
                        temperatureCelsius = temp,
                        condition = wmoDescription(code),
                        windKmh = wind,
                        highCelsius = high,
                        lowCelsius = low
                    )
                }
            }
        }

    private fun wmoDescription(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2, 3 -> "Partly cloudy"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snow"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Variable conditions"
    }
}

@Singleton
class WebSearchService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun instantAnswer(query: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
                .header("User-Agent", "JarvisAndroidAssistant/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw HttpStatusException(res.code, "Search unavailable")
                val obj = json.parseToJsonElement(res.body.string()).jsonObject
                val abstractText = obj["AbstractText"]?.jsonPrimitive?.content.orEmpty()
                val answer = obj["Answer"]?.jsonPrimitive?.content.orEmpty()
                val heading = obj["Heading"]?.jsonPrimitive?.content.orEmpty()
                val related = obj["RelatedTopics"]?.jsonArray
                    ?.take(3)
                    ?.mapNotNull { it.jsonObject["Text"]?.jsonPrimitive?.content }
                    .orEmpty()

                buildString {
                    if (answer.isNotBlank()) appendLine(answer)
                    if (abstractText.isNotBlank()) appendLine(if (heading.isNotBlank()) "$heading: $abstractText" else abstractText)
                    if (related.isNotEmpty()) {
                        appendLine("Related:")
                        related.forEach { appendLine("• $it") }
                    }
                    if (isBlank()) append("No instant summary found for '$query'.")
                }.trim()
            }
        }
    }
}
