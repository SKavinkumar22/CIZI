package com.cizi.assistant

import com.cizi.assistant.travel.*
import org.junit.Assert.*
import org.junit.Test

class TravelProviderTest {
    private val origin = TravelPlace("Synthetic origin", 12.9, 77.6)
    private val destination = TravelPlace("Synthetic destination", 13.0, 77.7)
    private val routeJson = """{"features":[{"properties":{"distance":10843,"time":780},"geometry":{"type":"LineString","coordinates":[[77.6,12.9],[77.7,13.0]]}}]}"""

    @Test fun manualGeocodingValidatesAndBoundsProviderResults() {
        val found = GeoapifyTravelClient.parsePlaces("""{"results":[{"formatted":"Synthetic destination","lat":13.0,"lon":77.7},{"formatted":"bad","lat":100,"lon":0}]}""")
        assertEquals(1, found.size)
        assertEquals("Synthetic destination", found.single().name)
    }

    @Test fun reverseGeocodingUsesOnlyExplicitCoordinates() {
        val urls = mutableListOf<String>()
        val client = GeoapifyTravelClient("synthetic-provider-key-123456", getText = { url ->
            urls += url
            """{"results":[{"formatted":"Synthetic Area, Synthetic City","lat":12.9,"lon":77.6}]}"""
        })
        val place = client.reverseGeocode(12.9, 77.6)
        assertEquals("Synthetic Area, Synthetic City", place.name)
        assertTrue(urls.single().contains("lat=12.900000"))
        assertTrue(urls.single().contains("lon=77.600000"))
        assertTrue(urls.single().startsWith("https://api.geoapify.com/v1/geocode/reverse?"))
    }

    @Test fun routeParserUsesProviderDistanceDurationAndGeometry() {
        val route = GeoapifyTravelClient.parseRoute(routeJson, origin, destination, TravelMode.CAR)
        assertEquals(10.843, route.distanceKm, 0.001)
        assertEquals(13, route.durationMinutes)
        assertEquals(listOf(12.9 to 77.6, 13.0 to 77.7), route.geometry)
    }

    @Test fun routeParserFlattensGeoJsonMultiLineStringLegs() {
        val multiLine = """{"features":[{"properties":{"distance":10843,"time":780},"geometry":{"type":"MultiLineString","coordinates":[[[77.6,12.9],[77.65,12.95]],[[77.65,12.95],[77.7,13.0]]]}}]}"""
        val route = GeoapifyTravelClient.parseRoute(multiLine, origin, destination, TravelMode.CAR)
        assertEquals(10.843, route.distanceKm, 0.001)
        assertEquals(13, route.durationMinutes)
        assertEquals(listOf(12.9 to 77.6, 12.95 to 77.65, 12.95 to 77.65, 13.0 to 77.7), route.geometry)
    }

    @Test fun vehicleAndTransitModesUseDistinctRealProviderProfiles() {
        val urls = mutableListOf<String>()
        val client = GeoapifyTravelClient("synthetic-provider-key-123456", getText = { url -> urls += url; routeJson })
        listOf(TravelMode.CAR, TravelMode.MOTORCYCLE, TravelMode.WALKING, TravelMode.TRANSIT).forEach { client.route(origin, destination, it) }
        assertTrue(urls[0].contains("mode=drive"))
        assertTrue(urls[1].contains("mode=motorcycle"))
        assertTrue(urls[2].contains("mode=walk"))
        assertTrue(urls[3].contains("mode=approximated_transit"))
        assertEquals(4, urls.distinct().size)
    }

    @Test fun providerErrorsNeverFallBackToSyntheticEstimate() {
        val client = GeoapifyTravelClient("synthetic-provider-key-123456", getText = { throw TravelProviderFailure("offline") })
        try { client.route(origin, destination, TravelMode.CAR); fail("Expected provider failure") }
        catch (failure: TravelProviderFailure) { assertEquals("offline", failure.message) }
    }
}
