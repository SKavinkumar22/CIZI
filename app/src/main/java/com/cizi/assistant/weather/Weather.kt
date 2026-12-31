package com.cizi.assistant.weather

import android.content.Context
import androidx.core.content.edit
import com.cizi.assistant.ai.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** A manually selected city or a one-shot foreground location. Coordinates stay local until a refresh is authorized. */
data class WeatherLocation(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val timezone: String = "auto"
) {
    init {
        require(name.isNotBlank() && name.length <= 120)
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(timezone.isNotBlank() && timezone.length <= 80)
    }
}

data class CurrentWeather(
    val time: String,
    val temperatureC: Double,
    val humidityPercent: Int,
    val rainMm: Double,
    val rainProbabilityPercent: Int?,
    val weatherCode: Int,
    val windKmh: Double
)

data class HourlyWeather(
    val time: String,
    val temperatureC: Double,
    val humidityPercent: Int,
    val rainProbabilityPercent: Int,
    val weatherCode: Int,
    val windKmh: Double
)

data class DailyWeather(
    val date: String,
    val minC: Double,
    val maxC: Double,
    val rainProbabilityPercent: Int,
    val rainMm: Double,
    val weatherCode: Int,
    val windMaxKmh: Double
)

data class WeatherSnapshot(
    val location: WeatherLocation,
    val current: CurrentWeather,
    val hourly: List<HourlyWeather>,
    val daily: List<DailyWeather>,
    val updatedAtEpochMillis: Long
) {
    init {
        require(hourly.isNotEmpty())
        require(daily.size == 7)
        require(updatedAtEpochMillis > 0)
    }

    fun isStale(nowMillis: Long, maxAgeMillis: Long = WeatherFreshness.MAX_AGE_MILLIS): Boolean =
        nowMillis < updatedAtEpochMillis || nowMillis - updatedAtEpochMillis > maxAgeMillis
}

object WeatherFreshness {
    const val MAX_AGE_MILLIS = 3 * 60 * 60 * 1000L
}

enum class WeatherFailureKind { CONSENT_REQUIRED, LOCATION_REQUIRED, INVALID_QUERY, NO_RESULTS, NETWORK, HTTP, INVALID_RESPONSE }
class WeatherFailure(val kind: WeatherFailureKind, message: String) : Exception(message)

interface WeatherApi {
    fun searchLocations(query: String, language: String): List<WeatherLocation>
    fun forecast(location: WeatherLocation, fetchedAtMillis: Long): WeatherSnapshot
}

/** User-triggered Open-Meteo REST requests only. It never starts a polling or background worker. */
class OpenMeteoClient(private val getText: (String) -> String = ::httpGet) : WeatherApi {
    override fun searchLocations(query: String, language: String): List<WeatherLocation> {
        val cleaned = query.trim()
        if (cleaned.length !in 2..120) throw WeatherFailure(WeatherFailureKind.INVALID_QUERY, "Enter a city or postal code.")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=${encode(cleaned)}&count=5&language=${encode(language)}&format=json"
        return WeatherJsonParser.parseLocations(getText(url))
    }

    override fun forecast(location: WeatherLocation, fetchedAtMillis: Long): WeatherSnapshot {
        val lat = String.format(Locale.US, "%.6f", location.latitude)
        val lon = String.format(Locale.US, "%.6f", location.longitude)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m" +
            "&hourly=temperature_2m,relative_humidity_2m,precipitation_probability,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,wind_speed_10m_max" +
            "&forecast_days=7&timezone=${encode(location.timezone)}"
        return WeatherJsonParser.parseForecast(getText(url), location, fetchedAtMillis)
    }

    private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}

private fun httpGet(url: String): String {
    val connection = try { URL(url).openConnection() as HttpURLConnection }
    catch (_: Exception) { throw WeatherFailure(WeatherFailureKind.NETWORK, "Weather service is unavailable.") }
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 7_000
        connection.readTimeout = 9_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        val status = connection.responseCode
        if (status !in 200..299) throw WeatherFailure(WeatherFailureKind.HTTP, "Weather service returned an error.")
        val bytes = connection.inputStream.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > 512_000) throw WeatherFailure(WeatherFailureKind.INVALID_RESPONSE, "Weather response was too large.")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        return bytes.toString(StandardCharsets.UTF_8)
    } catch (error: WeatherFailure) {
        throw error
    } catch (_: IOException) {
        throw WeatherFailure(WeatherFailureKind.NETWORK, "Weather service could not be reached.")
    } finally {
        connection.disconnect()
    }
}

object WeatherJsonParser {
    fun parseLocations(source: String): List<WeatherLocation> = guarded {
        val root = source.objectValue()
        if (root["error"] == true) throw WeatherFailure(WeatherFailureKind.HTTP, "Location search was rejected.")
        val results = root["results"] as? List<*> ?: return@guarded emptyList()
        results.mapNotNull { raw ->
            val item = raw as? Map<*, *> ?: return@mapNotNull null
            val name = item["name"] as? String ?: return@mapNotNull null
            val lat = (item["latitude"] as? Number)?.toDouble() ?: return@mapNotNull null
            val lon = (item["longitude"] as? Number)?.toDouble() ?: return@mapNotNull null
            val admin = item["admin1"] as? String
            val country = item["country"] as? String
            val display = listOf(name, admin, country).filterNot { it.isNullOrBlank() }.joinToString(", ").take(120)
            runCatching { WeatherLocation(display, lat, lon, (item["timezone"] as? String).orEmpty().ifBlank { "auto" }) }.getOrNull()
        }.distinctBy { Triple(it.name.lowercase(Locale.ROOT), it.latitude, it.longitude) }.take(5)
    }

    fun parseForecast(source: String, location: WeatherLocation, fetchedAtMillis: Long): WeatherSnapshot = guarded {
        require(fetchedAtMillis > 0)
        val root = source.objectValue()
        if (root["error"] == true) throw WeatherFailure(WeatherFailureKind.HTTP, "Forecast request was rejected.")
        val current = (root["current"] as? Map<*, *>) ?: invalid()
        val hourly = (root["hourly"] as? Map<*, *>) ?: invalid()
        val daily = (root["daily"] as? Map<*, *>) ?: invalid()

        val times = hourly.stringList("time")
        val hourTemp = hourly.numberList("temperature_2m")
        val hourHumidity = hourly.numberList("relative_humidity_2m")
        val hourRain = hourly.numberList("precipitation_probability")
        val hourCodes = hourly.numberList("weather_code")
        val hourWind = hourly.numberList("wind_speed_10m")
        val count = listOf(hourTemp.size, hourHumidity.size, hourRain.size, hourCodes.size, hourWind.size).minOrNull() ?: invalid()
        if (times.size < 1 || count < 1) invalid()
        val hours = (0 until minOf(times.size, count, 24)).map { i ->
            HourlyWeather(times[i], hourTemp[i], percent(hourHumidity[i]), percent(hourRain[i]), hourCodes[i].toInt(), hourWind[i])
        }

        val dayTimes = daily.stringList("time")
        val dayMax = daily.numberList("temperature_2m_max")
        val dayMin = daily.numberList("temperature_2m_min")
        val dayRain = daily.numberList("precipitation_probability_max")
        val dayPrecip = daily.numberList("precipitation_sum")
        val dayCodes = daily.numberList("weather_code")
        val dayWind = daily.numberList("wind_speed_10m_max")
        if (dayTimes.size < 7 || listOf(dayMax.size, dayMin.size, dayRain.size, dayPrecip.size, dayCodes.size, dayWind.size).any { it < 7 }) invalid()
        val days = (0 until 7).map { i ->
            DailyWeather(dayTimes[i], dayMin[i], dayMax[i], percent(dayRain[i]), dayPrecip[i], dayCodes[i].toInt(), dayWind[i])
        }

        val currentTime = current.stringValue("time")
        val currentRain = hours.firstOrNull { it.time >= currentTime }?.rainProbabilityPercent
        WeatherSnapshot(
            location,
            CurrentWeather(
                currentTime,
                current.numberValue("temperature_2m"),
                percent(current.numberValue("relative_humidity_2m")),
                current.numberValue("precipitation"),
                currentRain,
                current.numberValue("weather_code").toInt(),
                current.numberValue("wind_speed_10m")
            ),
            hours,
            days,
            fetchedAtMillis
        )
    }

    private inline fun <T> guarded(block: () -> T): T = try { block() } catch (failure: WeatherFailure) {
        throw failure
    } catch (_: Exception) {
        throw WeatherFailure(WeatherFailureKind.INVALID_RESPONSE, "Weather data was incomplete or invalid.")
    }

    private fun invalid(): Nothing = throw WeatherFailure(WeatherFailureKind.INVALID_RESPONSE, "Weather data was incomplete or invalid.")
    private fun String.objectValue(): Map<String, Any?> {
        val parsed = Json.parse(this) as? Map<*, *> ?: invalid()
        return parsed.entries.associate { (key, value) -> (key as? String ?: invalid()) to value }
    }
    private fun Map<*, *>.stringValue(key: String) = this[key] as? String ?: invalid()
    private fun Map<*, *>.numberValue(key: String) = (this[key] as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: invalid()
    private fun Map<*, *>.stringList(key: String): List<String> = (this[key] as? List<*>)?.map { it as? String ?: invalid() } ?: invalid()
    private fun Map<*, *>.numberList(key: String): List<Double> = (this[key] as? List<*>)?.map { (it as? Number)?.toDouble()?.takeIf(Double::isFinite) ?: invalid() } ?: invalid()
    private fun percent(value: Double) = value.toInt().coerceIn(0, 100)
}

data class SavedWeatherPlace(val label: String, val location: WeatherLocation)

interface WeatherStore {
    fun requestsAllowed(): Boolean
    fun setRequestsAllowed(allowed: Boolean)
    fun selectedLocation(): WeatherLocation?
    fun setSelectedLocation(location: WeatherLocation?)
    fun snapshot(): WeatherSnapshot?
    fun setSnapshot(snapshot: WeatherSnapshot?)
    fun savedPlaces(): List<SavedWeatherPlace> = emptyList()
    fun savePlace(label: String, location: WeatherLocation) = Unit
    fun removePlace(label: String) = Unit
}

class AndroidWeatherStore(context: Context, fileName: String = "weather_v1") : WeatherStore {
    private val prefs = context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    override fun requestsAllowed() = prefs.getBoolean("external_requests_allowed", false)
    override fun setRequestsAllowed(allowed: Boolean) { prefs.edit { putBoolean("external_requests_allowed", allowed) } }
    override fun selectedLocation(): WeatherLocation? = prefs.getString("location", null)?.let(WeatherCodec::decodeLocation)
    override fun setSelectedLocation(location: WeatherLocation?) {
        prefs.edit { putString("location", location?.let(WeatherCodec::encodeLocation)) }
    }
    override fun snapshot(): WeatherSnapshot? = prefs.getString("snapshot", null)?.let(WeatherCodec::decodeSnapshot)
    override fun setSnapshot(snapshot: WeatherSnapshot?) {
        prefs.edit { putString("snapshot", snapshot?.let(WeatherCodec::encodeSnapshot)) }
    }
    override fun savedPlaces(): List<SavedWeatherPlace> = prefs.all.entries.mapNotNull { (key, raw) ->
        if (!key.startsWith(SAVED_PREFIX)) return@mapNotNull null
        val label = key.removePrefix(SAVED_PREFIX)
        val place = (raw as? String)?.let(WeatherCodec::decodeLocation) ?: return@mapNotNull null
        SavedWeatherPlace(label, place)
    }.sortedBy { it.label }
    override fun savePlace(label: String, location: WeatherLocation) {
        val clean = label.trim().lowercase(Locale.ROOT)
        require(clean.matches(Regex("[a-z0-9 _-]{2,32}")))
        check(prefs.edit().putString(SAVED_PREFIX + clean, WeatherCodec.encodeLocation(location)).commit())
    }
    override fun removePlace(label: String) {
        val clean = label.trim().lowercase(Locale.ROOT)
        require(clean.matches(Regex("[a-z0-9 _-]{2,32}")))
        check(prefs.edit().remove(SAVED_PREFIX + clean).commit())
    }
    private companion object { const val SAVED_PREFIX = "saved_place_" }
}

class WeatherRepository(
    private val api: WeatherApi,
    private val store: WeatherStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun requestsAllowed() = store.requestsAllowed()
    fun setRequestsAllowed(allowed: Boolean) = store.setRequestsAllowed(allowed)
    fun selectedLocation() = store.selectedLocation()
    fun cachedForecast() = store.snapshot()
    fun chooseLocation(location: WeatherLocation) = store.setSelectedLocation(location)
    fun clearLocation() = store.setSelectedLocation(null)
    fun savedPlaces() = store.savedPlaces()
    fun savePlace(label: String, location: WeatherLocation) = store.savePlace(label, location)
    fun removePlace(label: String) = store.removePlace(label)

    fun searchLocations(query: String, language: String = "en"): List<WeatherLocation> {
        requireConsent()
        if (query.trim().length !in 2..120) throw WeatherFailure(WeatherFailureKind.INVALID_QUERY, "Enter a city or postal code.")
        return api.searchLocations(query.trim(), language).also {
            if (it.isEmpty()) throw WeatherFailure(WeatherFailureKind.NO_RESULTS, "No matching location was found.")
        }
    }

    fun refresh(): WeatherSnapshot {
        requireConsent()
        val location = store.selectedLocation() ?: throw WeatherFailure(WeatherFailureKind.LOCATION_REQUIRED, "Choose a location first.")
        val result = api.forecast(location, clock())
        store.setSnapshot(result)
        return result
    }

    private fun requireConsent() {
        if (!store.requestsAllowed()) throw WeatherFailure(WeatherFailureKind.CONSENT_REQUIRED, "Allow external weather requests first.")
    }
}

object WeatherCodec {
    fun encodeLocation(location: WeatherLocation) = "{\"name\":${Json.quote(location.name)},\"latitude\":${number(location.latitude)},\"longitude\":${number(location.longitude)},\"timezone\":${Json.quote(location.timezone)}}"
    fun decodeLocation(source: String): WeatherLocation? = runCatching {
        val value = Json.parse(source) as Map<*, *>
        WeatherLocation(value["name"] as String, (value["latitude"] as Number).toDouble(), (value["longitude"] as Number).toDouble(), value["timezone"] as String)
    }.getOrNull()

    fun encodeSnapshot(value: WeatherSnapshot): String = buildString {
        append("{\"location\":${encodeLocation(value.location)},\"updated\":${value.updatedAtEpochMillis},")
        append("\"current\":{\"time\":${Json.quote(value.current.time)},\"temp\":${number(value.current.temperatureC)},\"humidity\":${value.current.humidityPercent},\"rainMm\":${number(value.current.rainMm)},\"rainChance\":${value.current.rainProbabilityPercent ?: -1},\"code\":${value.current.weatherCode},\"wind\":${number(value.current.windKmh)}},")
        append("\"hourly\":[")
        append(value.hourly.joinToString(",") { "{\"time\":${Json.quote(it.time)},\"temp\":${number(it.temperatureC)},\"humidity\":${it.humidityPercent},\"rain\":${it.rainProbabilityPercent},\"code\":${it.weatherCode},\"wind\":${number(it.windKmh)}}" })
        append("],\"daily\":[")
        append(value.daily.joinToString(",") { "{\"date\":${Json.quote(it.date)},\"min\":${number(it.minC)},\"max\":${number(it.maxC)},\"rainChance\":${it.rainProbabilityPercent},\"rainMm\":${number(it.rainMm)},\"code\":${it.weatherCode},\"windMax\":${number(it.windMaxKmh)}}" })
        append("]}")
    }

    fun decodeSnapshot(source: String): WeatherSnapshot? = runCatching {
        val root = Json.parse(source) as Map<*, *>
        val location = decodeLocation(Json.quoteMap(root["location"] as Map<*, *>)) ?: error("bad location")
        val current = root["current"] as Map<*, *>
        val hourly = (root["hourly"] as List<*>).map { raw ->
            val row = raw as Map<*, *>
            HourlyWeather(row["time"] as String, (row["temp"] as Number).toDouble(), (row["humidity"] as Number).toInt(), (row["rain"] as Number).toInt(), (row["code"] as Number).toInt(), (row["wind"] as Number).toDouble())
        }
        val daily = (root["daily"] as List<*>).map { raw ->
            val row = raw as Map<*, *>
            DailyWeather(row["date"] as String, (row["min"] as Number).toDouble(), (row["max"] as Number).toDouble(), (row["rainChance"] as Number).toInt(), (row["rainMm"] as Number).toDouble(), (row["code"] as Number).toInt(), (row["windMax"] as Number).toDouble())
        }
        val chance = (current["rainChance"] as Number).toInt().takeIf { it >= 0 }
        WeatherSnapshot(location, CurrentWeather(current["time"] as String, (current["temp"] as Number).toDouble(), (current["humidity"] as Number).toInt(), (current["rainMm"] as Number).toDouble(), chance, (current["code"] as Number).toInt(), (current["wind"] as Number).toDouble()), hourly, daily, (root["updated"] as Number).toLong())
    }.getOrNull()

    private fun Json.quoteMap(map: Map<*, *>) = "{\"name\":${Json.quote(map["name"] as String)},\"latitude\":${map["latitude"]},\"longitude\":${map["longitude"]},\"timezone\":${Json.quote(map["timezone"] as String)}}"
    private fun number(value: Double) = String.format(Locale.US, "%.4f", value)
}

enum class WeatherTip { UMBRELLA, RAINCOAT, WATER }
object WeatherAdvice {
    fun from(snapshot: WeatherSnapshot?): List<WeatherTip> {
        if (snapshot == null) return emptyList()
        val nextHours = snapshot.hourly.take(12).maxOfOrNull { it.rainProbabilityPercent }
        val chance = maxOf(nextHours ?: 0, snapshot.daily.firstOrNull()?.rainProbabilityPercent ?: 0)
        val tips = mutableListOf<WeatherTip>()
        if (chance >= 40) tips += WeatherTip.UMBRELLA
        if (chance >= 65) tips += WeatherTip.RAINCOAT
        if (maxOf(snapshot.current.temperatureC, snapshot.daily.firstOrNull()?.maxC ?: snapshot.current.temperatureC) >= 35.0) tips += WeatherTip.WATER
        return tips
    }
}

fun weatherCondition(code: Int): WeatherCondition = when (code) {
    0 -> WeatherCondition.CLEAR
    1, 2 -> WeatherCondition.PARTLY_CLOUDY
    3 -> WeatherCondition.CLOUDY
    45, 48 -> WeatherCondition.FOG
    in 51..67, in 80..82 -> WeatherCondition.RAIN
    in 71..77, 85, 86 -> WeatherCondition.SNOW
    in 95..99 -> WeatherCondition.THUNDER
    else -> WeatherCondition.UNKNOWN
}
enum class WeatherCondition { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, RAIN, SNOW, THUNDER, UNKNOWN }

object WeatherIntent {
    private val patterns = listOf(
        Regex("^(?:what(?:'s| is) (?:the )?weather(?: like)?(?: (?:in .+?)?)?(?: today| tomorrow)?|weather (?:today|tomorrow|forecast)(?: in .+)?|show (?:me )?(?:the )?forecast(?: for .+)?|will it rain(?: in .+?)?(?: today| tomorrow)?|is it raining(?: in .+?)?(?: today| tomorrow)?|should i (?:carry|take) (?:an? )?(?:umbrella|raincoat)(?: in .+)?|do i need an umbrella(?: in .+)?)(?:\\??)$", RegexOption.IGNORE_CASE),
        Regex(".*(?:மழை பெய்யுமா|வானிலை எப்படி|மழை வருமா).*"),
        Regex(".*(?:mazhai varuma|weather eppadi irukku).*", RegexOption.IGNORE_CASE)
    )
    fun matches(text: String) = patterns.any { it.matches(text.trim()) }
    fun locationQuery(text: String): String? {
        val cleaned = text.trim().removeSuffix("?").trim()
        val match = Regex("(?i)^will it rain in (.+?)(?: today| tomorrow)?$").matchEntire(cleaned)
            ?: Regex("(?i)^is it raining in (.+?)(?: today| tomorrow)?$").matchEntire(cleaned)
        return match?.groupValues?.get(1)?.trim()?.takeIf { it.length in 2..80 }
    }
    fun isTomorrowQuestion(text: String): Boolean {
        val normalized = text.lowercase(Locale.ROOT)
        return normalized.contains("tomorrow") || normalized.contains("naalai") || normalized.contains("naalaikku") || normalized.contains("நாளை")
    }

    fun reply(snapshot: WeatherSnapshot?, nowMillis: Long): String {
        if (snapshot == null) return "I don't have a saved forecast yet. Open Weather, choose a location, allow weather requests if you want, then refresh."
        val current = snapshot.current
        val rain = current.rainProbabilityPercent?.let { " Rain chance: $it%." }.orEmpty()
        val freshness = if (snapshot.isStale(nowMillis)) " This saved forecast is stale; refresh it in Weather." else ""
        return "For ${snapshot.location.name}, ${current.temperatureC.toInt()}°C and ${conditionText(weatherCondition(current.weatherCode))}. Humidity ${current.humidityPercent}%, wind ${current.windKmh.toInt()} km/h.$rain$freshness"
    }

    private fun conditionText(condition: WeatherCondition) = when (condition) {
        WeatherCondition.CLEAR -> "clear"
        WeatherCondition.PARTLY_CLOUDY -> "partly cloudy"
        WeatherCondition.CLOUDY -> "cloudy"
        WeatherCondition.FOG -> "foggy"
        WeatherCondition.RAIN -> "rain is possible"
        WeatherCondition.SNOW -> "snow is possible"
        WeatherCondition.THUNDER -> "thunderstorms are possible"
        WeatherCondition.UNKNOWN -> "conditions are unavailable"
    }
}