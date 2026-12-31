package com.cizi.assistant

import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import com.cizi.assistant.travel.*
import com.cizi.assistant.weather.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TravelTest {
    @Test fun localSearchReturnsOnlyFixedDemoPlaces() {
        assertTrue(OfflineDemoTravelProvider.search("  ").isEmpty())
        assertEquals("Demo Station", OfflineDemoTravelProvider.search("station").single().name)
        assertEquals(4, OfflineDemoTravelProvider.search("demo").size)
        assertTrue(OfflineDemoTravelProvider.search("unknown city").isEmpty())
    }

    @Test fun routeIsDeterministicAndModesHaveDistinctEtas() {
        val destination = OfflineDemoTravelProvider.search("campus").single()
        val estimates = TravelMode.entries.map {
            OfflineDemoTravelProvider.estimate(OfflineDemoTravelProvider.origin, destination, it)
        }
        assertEquals(4, estimates.map { it.mode }.distinct().size)
        assertEquals(1, estimates.map { it.distanceKm }.distinct().size)
        assertEquals(4, estimates.map { it.etaMinutes }.distinct().size)
        assertTrue(estimates.all { it.isSynthetic && it.distanceKm > 0 && it.etaMinutes > 0 })
        assertEquals(estimates.first(), OfflineDemoTravelProvider.estimate(
            OfflineDemoTravelProvider.origin, destination, estimates.first().mode))
    }

    @Test fun routeRejectsSameOriginAndDestination() {
        try {
            OfflineDemoTravelProvider.estimate(
                OfflineDemoTravelProvider.origin, OfflineDemoTravelProvider.origin, TravelMode.CAR)
            fail("same place route should fail")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun departureSeparatesTravelPreparationSafetyAndWeatherBuffers() {
        val route = OfflineDemoTravelProvider.estimate(
            OfflineDemoTravelProvider.origin,
            OfflineDemoTravelProvider.search("station").single(),
            TravelMode.CAR)
        val arrival = LocalDateTime.of(2027, 1, 5, 10, 0)
        val plan = OfflineDemoTravelProvider.departure(arrival, route, 15, 10, 8)
        assertEquals(arrival.minusMinutes((route.etaMinutes + 33).toLong()), plan.departAt)
        assertEquals(arrival.minusMinutes((route.etaMinutes + 18).toLong()), plan.departAt.plusMinutes(15))
    }

    @Test fun conflictDetectionIncludesTravelBufferAndIgnoresCompletedOtherDays() {
        val day = LocalDate.of(2027, 1, 5)
        val overlapping = Task("Review", 9 * 60 + 20, Rank.NORMAL, startDate = day)
        val completed = Task("Done", 9 * 60 + 30, Rank.NORMAL, done = true, startDate = day)
        val otherDay = Task("Tomorrow", 9 * 60 + 30, Rank.NORMAL, startDate = day.plusDays(1))
        val conflicts = TravelConflictDetector.conflicts(
            listOf(overlapping, completed, otherDay), day,
            day.atTime(9, 0), day.atTime(9, 45))
        assertEquals(listOf(overlapping), conflicts)
    }

    @Test fun staleWeatherNeverCreatesTravelAdviceOrBuffer() {
        val location = WeatherLocation("Synthetic", 12.0, 77.0)
        val snapshot = WeatherSnapshot(location,
            CurrentWeather("2027-01-05T09:00", 35.0, 70, 1.0, 90, 61, 10.0),
            listOf(HourlyWeather("2027-01-05T09:00", 35.0, 70, 90, 61, 10.0)),
            (1..7).map { DailyWeather("2027-01-0$it", 28.0, 36.0, 90, 8.0, 61, 20.0) },
            System.currentTimeMillis() - WeatherFreshness.MAX_AGE_MILLIS - 1)
        val tips = WeatherTravelAdvice.tips(snapshot, LocalDate.of(2027, 1, 5), System.currentTimeMillis())
        assertEquals(setOf(WeatherTravelTip.STALE), tips)
        assertEquals(0, WeatherTravelAdvice.extraMinutes(tips))
    }

    @Test fun freshRainAndHeatAdviceAddsGroundedBufferAndChecklist() {
        val location = WeatherLocation("Synthetic", 12.0, 77.0)
        val date = LocalDate.now()
        val snapshot = WeatherSnapshot(location,
            CurrentWeather(date.toString() + "T09:00", 35.0, 70, 1.0, 90, 61, 10.0),
            listOf(HourlyWeather(date.toString() + "T09:00", 35.0, 70, 90, 61, 10.0)),
            (0..6).map { offset ->
                val d = date.plusDays(offset.toLong())
                DailyWeather(d.toString(), 28.0, 36.0, 80, 8.0, 61, 20.0)
            }, System.currentTimeMillis())
        val tips = WeatherTravelAdvice.tips(snapshot, date, System.currentTimeMillis())
        assertTrue(WeatherTravelTip.UMBRELLA in tips)
        assertTrue(WeatherTravelTip.WATER in tips)
        assertEquals(10, WeatherTravelAdvice.extraMinutes(tips))
        assertTrue(PreparationChecklist.forTitle("Gym").any { it.contains("water", true) })
        assertTrue(PreparationChecklist.forTitle("Interview").any { it.contains("resume", true) })
    }

    @Test fun dailySummaryUsesOnlyProvidedPlannerRows() {
        val day = LocalDate.now()
        val tasks = listOf(
            Task("Earlier", 7 * 60, Rank.NORMAL, startDate = day),
            Task("Done", 8 * 60, Rank.LOW, done = true, startDate = day),
            Task("Next", 10 * 60, Rank.HIGH, startDate = day)
        )
        val summary = DailyScheduleSummary.from(tasks, 9 * 60)
        assertEquals(3, summary.total)
        assertEquals(1, summary.completed)
        assertEquals(1, summary.overdue)
        assertEquals("Next", summary.next?.title)
    }

    @Test fun travelIntentMatchesExplicitQueriesOnly() {
        assertEquals("Demo Station", TravelIntent.destination("How long to Demo Station?"))
        assertEquals("Demo Park", TravelIntent.destination("route to Demo Park"))
        assertNull(TravelIntent.destination("How does traffic work?"))
        assertNull(TravelIntent.destination("What is the weather?"))
        assertNull(TravelIntent.destination("tell me about traffic"))
    }
}