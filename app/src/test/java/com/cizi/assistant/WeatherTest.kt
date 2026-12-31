package com.cizi.assistant

import com.cizi.assistant.weather.*
import org.junit.Assert.*
import org.junit.Test

class WeatherTest {
    private class Store : WeatherStore {
        var allowed = false
        var location: WeatherLocation? = null
        var saved: WeatherSnapshot? = null
        val places = linkedMapOf<String, WeatherLocation>()
        override fun requestsAllowed() = allowed
        override fun setRequestsAllowed(allowed: Boolean) { this.allowed = allowed }
        override fun selectedLocation() = location
        override fun setSelectedLocation(location: WeatherLocation?) { this.location = location }
        override fun snapshot() = saved
        override fun setSnapshot(snapshot: WeatherSnapshot?) { saved = snapshot }
        override fun savedPlaces() = places.map { SavedWeatherPlace(it.key, it.value) }
        override fun savePlace(label: String, location: WeatherLocation) { places[label] = location }
        override fun removePlace(label: String) { places.remove(label) }
    }

    private class FakeApi : WeatherApi {
        var searches = 0
        var forecasts = 0
        var failForecast = false
        override fun searchLocations(query: String, language: String): List<WeatherLocation> {
            searches++
            return listOf(WeatherLocation("Synthetic City, Test State, Testland", 12.9, 77.6, "Asia/Kolkata"))
        }
        override fun forecast(location: WeatherLocation, fetchedAtMillis: Long): WeatherSnapshot {
            forecasts++
            if (failForecast) throw WeatherFailure(WeatherFailureKind.NETWORK, "offline")
            return WeatherJsonParser.parseForecast(sampleForecastJson(), location, fetchedAtMillis)
        }
    }

    @Test fun parsesCurrentHourlyAndExactlySevenDailyForecasts() {
        val location = WeatherLocation("Synthetic City", 12.9, 77.6, "Asia/Kolkata")
        val snapshot = WeatherJsonParser.parseForecast(sampleForecastJson(), location, 1234L)
        assertEquals(31.5, snapshot.current.temperatureC, 0.001)
        assertEquals(66, snapshot.current.humidityPercent)
        assertEquals(80, snapshot.current.rainProbabilityPercent)
        assertEquals(17.2, snapshot.current.windKmh, 0.001)
        assertEquals(24, snapshot.hourly.size)
        assertEquals(7, snapshot.daily.size)
        assertEquals(45, snapshot.daily[0].rainProbabilityPercent)
    }

    @Test fun geocoderParsesAndValidatesCoordinateResults() {
        val json = """{"results":[{"name":"Synthetic City","admin1":"Test State","country":"Testland","latitude":12.9,"longitude":77.6,"timezone":"Asia/Kolkata"}]}"""
        val found = WeatherJsonParser.parseLocations(json)
        assertEquals(1, found.size)
        assertEquals("Synthetic City, Test State, Testland", found.single().name)
        assertEquals("Asia/Kolkata", found.single().timezone)
        assertTrue(WeatherJsonParser.parseLocations("{\"results\":[{\"name\":\"Bad\",\"latitude\":100,\"longitude\":0}]}").isEmpty())
    }

    @Test fun noExternalCallOccursBeforeExplicitConsent() {
        val api = FakeApi()
        val store = Store().apply { location = WeatherLocation("Synthetic City", 12.9, 77.6) }
        val repository = WeatherRepository(api, store) { 999L }
        assertFailure(WeatherFailureKind.CONSENT_REQUIRED) { repository.searchLocations("Synthetic City") }
        assertFailure(WeatherFailureKind.CONSENT_REQUIRED) { repository.refresh() }
        assertEquals(0, api.searches)
        assertEquals(0, api.forecasts)
    }

    @Test fun consentAllowsExplicitSearchAndRefreshAndPersistsTimestamp() {
        val api = FakeApi()
        val store = Store()
        val repository = WeatherRepository(api, store) { 1_000_000L }
        repository.setRequestsAllowed(true)
        val location = repository.searchLocations("Synthetic City").single()
        repository.chooseLocation(location)
        val snapshot = repository.refresh()
        assertEquals(1, api.searches)
        assertEquals(1, api.forecasts)
        assertEquals(1_000_000L, snapshot.updatedAtEpochMillis)
        assertEquals(snapshot, repository.cachedForecast())
    }

    @Test fun failedRefreshKeepsLastGoodCachedForecast() {
        val api = FakeApi()
        val store = Store().apply { allowed = true; location = WeatherLocation("Synthetic City", 12.9, 77.6) }
        val repository = WeatherRepository(api, store) { 2_000L }
        val saved = repository.refresh()
        api.failForecast = true
        assertFailure(WeatherFailureKind.NETWORK) { repository.refresh() }
        assertEquals(saved, repository.cachedForecast())
    }

    @Test fun cacheCodecRoundTripsLocationAndAllForecastFields() {
        val original = WeatherJsonParser.parseForecast(sampleForecastJson(), WeatherLocation("Synthetic City", 12.9, 77.6, "Asia/Kolkata"), 10_000L)
        assertEquals(original, WeatherCodec.decodeSnapshot(WeatherCodec.encodeSnapshot(original)))
        assertEquals(original.location, WeatherCodec.decodeLocation(WeatherCodec.encodeLocation(original.location)))
    }

    @Test fun staleThresholdIsThreeHoursAndFutureTimestampIsStale() {
        val snapshot = WeatherJsonParser.parseForecast(sampleForecastJson(), WeatherLocation("Synthetic City", 12.9, 77.6), 10_000L)
        assertFalse(snapshot.isStale(10_000L + WeatherFreshness.MAX_AGE_MILLIS))
        assertTrue(snapshot.isStale(10_001L + WeatherFreshness.MAX_AGE_MILLIS))
        assertTrue(snapshot.isStale(9_999L))
    }

    @Test fun adviceIsGroundedInForecastAndEmptyWithoutData() {
        val snapshot = WeatherJsonParser.parseForecast(sampleForecastJson(), WeatherLocation("Synthetic City", 12.9, 77.6), 10_000L)
        assertTrue(WeatherAdvice.from(null).isEmpty())
        assertEquals(listOf(WeatherTip.UMBRELLA, WeatherTip.RAINCOAT, WeatherTip.WATER), WeatherAdvice.from(snapshot))
    }

    @Test fun weatherIntentDoesNotInterceptUnrelatedQuestionsAndUsesCacheOnly() {
        assertTrue(WeatherIntent.matches("What's the weather today?"))
        assertTrue(WeatherIntent.matches("Will it rain tomorrow?"))
        assertTrue(WeatherIntent.matches("Will it rain in Sample City tomorrow?"))
        assertEquals("Sample City", WeatherIntent.locationQuery("Will it rain in Sample City tomorrow?"))
        assertEquals("Sample City", WeatherIntent.locationQuery("Is it raining in Sample City today?"))
        assertNull(WeatherIntent.locationQuery("Will it rain tomorrow?"))
        assertTrue(WeatherIntent.matches("mazhai varuma"))
        assertTrue(WeatherIntent.isTomorrowQuestion("Will it rain tomorrow?"))
        assertTrue(WeatherIntent.isTomorrowQuestion("Naalai mazhai varuma?"))
        assertFalse(WeatherIntent.isTomorrowQuestion("What is the weather today?"))
        assertFalse(WeatherIntent.matches("What time is my task tomorrow?"))
        assertFalse(WeatherIntent.matches("How does rain form?"))
        assertTrue(WeatherIntent.reply(null, 1_000L).contains("saved forecast"))
        val snapshot = WeatherJsonParser.parseForecast(sampleForecastJson(), WeatherLocation("Synthetic City", 12.9, 77.6), 10_000L)
        assertTrue(WeatherIntent.reply(snapshot, 10_001L).contains("31°C"))
    }

    @Test fun invalidSearchQueryCannotCallProvider() {
        val api = FakeApi()
        val store = Store().apply { allowed = true }
        val repository = WeatherRepository(api, store)
        assertFailure(WeatherFailureKind.INVALID_QUERY) { repository.searchLocations(" ") }
        assertEquals(0, api.searches)
    }

    @Test fun savedManualPlacesCanBeReusedAndRemovedWithoutNetworkCalls() {
        val api = FakeApi()
        val store = Store()
        val repository = WeatherRepository(api, store)
        val home = WeatherLocation("Synthetic Home", 12.9, 77.6, "Asia/Kolkata")
        repository.savePlace("Home", home)
        assertEquals(home, repository.savedPlaces().single().location)
        repository.chooseLocation(repository.savedPlaces().single().location)
        assertEquals(home, repository.selectedLocation())
        repository.removePlace("Home")
        assertTrue(repository.savedPlaces().isEmpty())
        assertEquals(0, api.searches)
        assertEquals(0, api.forecasts)
    }

    @Test fun oneShotLocationTriesNetworkWhenGpsIsAvailableButHasNoFix() {
        assertEquals(listOf("gps", "network"), LocationPermissionPolicy.providerCandidates(true, true, true))
        assertEquals(listOf("network"), LocationPermissionPolicy.providerCandidates(false, true, true))
        assertTrue(LocationPermissionPolicy.providerCandidates(true, false, false).isEmpty())
    }

    @Test fun locationPermissionPromptRequiresExplicitWeatherAction() {
        assertEquals(LocationPermissionDecision.IGNORE, LocationPermissionPolicy.decide(false, true, true, false, false))
        assertEquals(LocationPermissionDecision.IGNORE, LocationPermissionPolicy.decide(true, false, true, false, false))
        assertEquals(LocationPermissionDecision.IGNORE, LocationPermissionPolicy.decide(true, true, false, false, false))
        assertEquals(LocationPermissionDecision.REQUEST_PERMISSION, LocationPermissionPolicy.decide(true, true, true, false, false))
        assertEquals(LocationPermissionDecision.ACQUIRE, LocationPermissionPolicy.decide(true, true, true, true, false))
        assertEquals(LocationPermissionDecision.ACQUIRE, LocationPermissionPolicy.decide(true, true, true, false, true))
    }
    private fun assertFailure(kind: WeatherFailureKind, work: () -> Unit) {
        try { work(); fail("Expected $kind") }
        catch (failure: WeatherFailure) { assertEquals(kind, failure.kind) }
    }

    private companion object {
        fun sampleForecastJson(): String {
        val times = (0 until 24).joinToString(",") { "\"2026-12-31T${it.toString().padStart(2, '0')}:00\"" }
        val values = (0 until 24).joinToString(",") { if (it == 0) "31.5" else "30.0" }
        val humidity = (0 until 24).joinToString(",") { if (it == 0) "66" else "60" }
        val rain = (0 until 24).joinToString(",") { if (it == 0) "80" else "25" }
        val codes = (0 until 24).joinToString(",") { if (it == 0) "61" else "2" }
        val wind = (0 until 24).joinToString(",") { if (it == 0) "17.2" else "8.0" }
        val dates = (1..7).joinToString(",") { "\"2026-12-${it.toString().padStart(2, '0')}\"" }
        val seven = (1..7).joinToString(",") { if (it == 1) "36.0" else "30.0" }
        val dailyRain = (1..7).joinToString(",") { if (it == 1) "45" else "10" }
        val dailyCode = (1..7).joinToString(",") { if (it == 1) "61" else "1" }
        val dailyPrecip = (1..7).joinToString(",") { if (it == 1) "4.2" else "0.0" }
        val dailyWind = (1..7).joinToString(",") { "20.0" }
        return """{"current":{"time":"2026-12-31T00:00","temperature_2m":31.5,"relative_humidity_2m":66,"precipitation":0.2,"weather_code":61,"wind_speed_10m":17.2},"hourly":{"time":[$times],"temperature_2m":[$values],"relative_humidity_2m":[$humidity],"precipitation_probability":[$rain],"weather_code":[$codes],"wind_speed_10m":[$wind]},"daily":{"time":[$dates],"temperature_2m_max":[$seven],"temperature_2m_min":[22,22,22,22,22,22,22],"precipitation_probability_max":[$dailyRain],"precipitation_sum":[$dailyPrecip],"weather_code":[$dailyCode],"wind_speed_10m_max":[$dailyWind]}}"""
        }
    }
}
