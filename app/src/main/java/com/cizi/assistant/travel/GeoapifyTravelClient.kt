package com.cizi.assistant.travel

import com.cizi.assistant.ai.Json
import com.cizi.assistant.weather.WeatherLocation
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** A geocoded destination from an explicit user search. */
data class TravelPlace(val name: String, val latitude: Double, val longitude: Double) {
    init {
        require(name.isNotBlank() && name.length <= 160)
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }
}

data class LiveRoute(val origin: TravelPlace, val destination: TravelPlace, val mode: TravelMode,
                     val distanceKm: Double, val durationMinutes: Int, val geometry: List<Pair<Double, Double>>) {
    init { require(distanceKm > 0 && durationMinutes > 0) }
}

interface TravelApi {
    fun search(query: String): List<TravelPlace>
    fun route(origin: TravelPlace, destination: TravelPlace, mode: TravelMode): LiveRoute
}

class TravelProviderFailure(message: String) : IOException(message)

/** Explicit, foreground-only Geoapify requests. Transit results are provider approximations; traffic incidents are not returned. */
class GeoapifyTravelClient(private val apiKey: String, private val getText: (String) -> String = ::httpsGet) : TravelApi {
    init { require(apiKey.trim().length in 16..256) { "Geoapify API key is invalid." } }

    override fun search(query: String): List<TravelPlace> {
        val q = query.trim()
        if (q.length !in 2..120) throw TravelProviderFailure("Enter a destination name or address.")
        val url = "https://api.geoapify.com/v1/geocode/search?text=${enc(q)}&limit=5&format=json&apiKey=${enc(apiKey)}"
        return parsePlaces(getText(url))
    }

    fun reverseGeocode(latitude: Double, longitude: Double): TravelPlace {
        require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0)
        val url = "https://api.geoapify.com/v1/geocode/reverse?lat=${String.format(Locale.US, "%.6f", latitude)}&lon=${String.format(Locale.US, "%.6f", longitude)}&format=json&apiKey=${enc(apiKey)}"
        return parsePlaces(getText(url)).firstOrNull() ?: throw TravelProviderFailure("No address was found for this location.")
    }

    override fun route(origin: TravelPlace, destination: TravelPlace, mode: TravelMode): LiveRoute {
        require(origin != destination) { "Choose a different destination." }
        val waypoints = String.format(Locale.US, "%.6f,%.6f|%.6f,%.6f", origin.latitude, origin.longitude, destination.latitude, destination.longitude)
        val url = "https://api.geoapify.com/v1/routing?waypoints=${enc(waypoints)}&mode=${mode.geoapifyMode}&format=geojson&apiKey=${enc(apiKey)}"
        return parseRoute(getText(url), origin, destination, mode)
    }

    companion object {
        fun parsePlaces(source: String): List<TravelPlace> = safe {
            val root = Json.parse(source) as? Map<*, *> ?: invalid()
            val results = root["results"] as? List<*> ?: emptyList<Any?>()
            results.mapNotNull { row ->
                val item = row as? Map<*, *> ?: return@mapNotNull null
                val name = (item["formatted"] as? String) ?: (item["name"] as? String) ?: return@mapNotNull null
                val lat = (item["lat"] as? Number)?.toDouble() ?: return@mapNotNull null
                val lon = (item["lon"] as? Number)?.toDouble() ?: return@mapNotNull null
                runCatching { TravelPlace(name, lat, lon) }.getOrNull()
            }.distinctBy { Triple(it.name, it.latitude, it.longitude) }.take(5)
        }

        fun parseRoute(source: String, origin: TravelPlace, destination: TravelPlace, mode: TravelMode): LiveRoute = safe {
            val root = Json.parse(source) as? Map<*, *> ?: invalid()
            val feature = (root["features"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: invalid()
            val props = feature["properties"] as? Map<*, *> ?: invalid()
            val distance = (props["distance"] as? Number)?.toDouble()?.div(1000.0) ?: invalid()
            val duration = (props["time"] as? Number)?.toDouble()?.div(60.0)?.toInt() ?: invalid()
            val geometry = feature["geometry"] as? Map<*, *> ?: invalid()
            val coordinates = geometry["coordinates"] as? List<*> ?: invalid()
            val lineCoordinates = when (geometry["type"] as? String) {
                "LineString" -> coordinates
                "MultiLineString" -> coordinates.flatMap { line ->
                    line as? List<*> ?: invalid()
                }
                else -> invalid()
            }
            val points = lineCoordinates.mapNotNull { pair ->
                val coords = pair as? List<*> ?: return@mapNotNull null
                if (coords.size < 2) return@mapNotNull null
                val lon = (coords[0] as? Number)?.toDouble() ?: return@mapNotNull null
                val lat = (coords[1] as? Number)?.toDouble() ?: return@mapNotNull null
                if (!lat.isFinite() || lat !in -90.0..90.0 || !lon.isFinite() || lon !in -180.0..180.0) null else lat to lon
            }
            if (!distance.isFinite() || distance !in 0.001..100_000.0 || duration !in 1..(60 * 24 * 30) || points.size < 2) invalid()
            LiveRoute(origin, destination, mode, distance, duration, points.take(4000))
        }

        private fun invalid(): Nothing = throw TravelProviderFailure("The route provider returned incomplete data.")
        private inline fun <T> safe(block: () -> T): T = try { block() } catch (failure: TravelProviderFailure) { throw failure } catch (_: Exception) { invalid() }
    }

    private fun enc(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    private val TravelMode.geoapifyMode: String get() = when (this) {
        TravelMode.CAR -> "drive"
        TravelMode.MOTORCYCLE -> "motorcycle"
        TravelMode.TRANSIT -> "approximated_transit"
        TravelMode.WALKING -> "walk"
    }
}

private fun httpsGet(url: String): String {
    val connection = try { URL(url).openConnection() as HttpURLConnection }
    catch (_: Exception) { throw TravelProviderFailure("Travel provider is unavailable.") }
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 7_000
        connection.readTimeout = 9_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        val status = connection.responseCode
        if (status !in 200..299) throw TravelProviderFailure("Travel provider request failed (HTTP $status). Check the provider key or free-tier quota.")
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        connection.inputStream.use { input -> while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > 512_000) throw TravelProviderFailure("Travel provider response was too large.")
            out.write(buffer, 0, read)
        } }
        return out.toString(StandardCharsets.UTF_8.name())
    } catch (failure: TravelProviderFailure) { throw failure }
      catch (_: IOException) { throw TravelProviderFailure("Could not connect to the travel provider.") }
    finally { connection.disconnect() }
}
