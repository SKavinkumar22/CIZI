package com.cizi.assistant.memory

import android.content.Context
import android.app.Instrumentation
import com.cizi.assistant.weather.*
import java.util.UUID

/** Local-only persistence integration checks using an isolated SharedPreferences file. */
internal fun Instrumentation.runWeatherStoreChecks(app: Context): String {
    val name = "weather-test-" + UUID.randomUUID().toString()
    try {
        val first = AndroidWeatherStore(app, name)
        check(!first.requestsAllowed()) { "Weather provider consent must default off" }
        first.setRequestsAllowed(true)
        val location = WeatherLocation("Synthetic Weather City", 12.9, 77.6, "Asia/Kolkata")
        first.setSelectedLocation(location)
        val api = object : WeatherApi {
            override fun searchLocations(query: String, language: String): List<WeatherLocation> = error("No provider request allowed in device fixture")
            override fun forecast(location: WeatherLocation, fetchedAtMillis: Long): WeatherSnapshot = error("No provider request allowed in device fixture")
        }
        val sampleJson = """{"current":{"time":"2026-12-31T10:00","temperature_2m":28,"relative_humidity_2m":60,"precipitation":0,"weather_code":1,"wind_speed_10m":9},"hourly":{"time":["2026-12-31T10:00"],"temperature_2m":[28],"relative_humidity_2m":[60],"precipitation_probability":[10],"weather_code":[1],"wind_speed_10m":[9]},"daily":{"time":["2026-12-31","2027-01-01","2027-01-02","2027-01-03","2027-01-04","2027-01-05","2027-01-06"],"temperature_2m_max":[30,30,30,30,30,30,30],"temperature_2m_min":[20,20,20,20,20,20,20],"precipitation_probability_max":[10,10,10,10,10,10,10],"precipitation_sum":[0,0,0,0,0,0,0],"weather_code":[1,1,1,1,1,1,1],"wind_speed_10m_max":[10,10,10,10,10,10,10]}}"""
        val snapshot = WeatherJsonParser.parseForecast(sampleJson, location, 1_800_000L)
        first.setSnapshot(snapshot)
        val reopened = AndroidWeatherStore(app, name)
        check(reopened.requestsAllowed())
        check(reopened.selectedLocation() == location)
        check(reopened.snapshot() == snapshot)
        reopened.setRequestsAllowed(false)
        check(reopened.snapshot() == snapshot) { "Disabling provider consent must retain local cached data" }
        val repository = WeatherRepository(api, reopened) { 1_900_000L }
        try {
            repository.searchLocations("Synthetic Weather City")
            error("Provider call was not blocked after consent was disabled")
        } catch (failure: WeatherFailure) {
            check(failure.kind == WeatherFailureKind.CONSENT_REQUIRED)
        }
        return "Weather consent/location/cache persisted in isolated SharedPreferences; consent gate blocked provider use."
    } finally {
        app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }
}