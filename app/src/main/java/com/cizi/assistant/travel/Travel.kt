package com.cizi.assistant.travel

import com.cizi.assistant.domain.Task
import com.cizi.assistant.weather.WeatherSnapshot
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.math.hypot

data class DemoPlace(val id: String, val name: String, val x: Float, val y: Float)

enum class TravelMode(val label: String, val averageKph: Double) {
    CAR("Driving", 34.0),
    MOTORCYCLE("Motorcycle", 31.0),
    TRANSIT("Transit", 22.0),
    WALKING("Walking", 4.5)
}

enum class TrafficLevel { LIGHT, MODERATE, HEAVY }

data class RouteEstimate(
    val origin: DemoPlace,
    val destination: DemoPlace,
    val mode: TravelMode,
    val distanceKm: Double,
    val baseMinutes: Int,
    val trafficDelayMinutes: Int,
    val trafficLevel: TrafficLevel,
    val etaMinutes: Int,
    val isSynthetic: Boolean = true
)

data class DeparturePlan(
    val arriveAt: LocalDateTime,
    val departAt: LocalDateTime,
    val route: RouteEstimate,
    val preparationMinutes: Int,
    val safetyMinutes: Int,
    val weatherMinutes: Int
)

enum class WeatherTravelTip { UMBRELLA, WATER, EXTRA_TIME, STALE, UNAVAILABLE }

object OfflineDemoTravelProvider {
    val origin = DemoPlace("demo-origin", "CIZI Demo Origin", 0f, 0f)
    val places = listOf(
        origin,
        DemoPlace("demo-station", "Demo Station", 3f, 2f),
        DemoPlace("demo-campus", "Demo Campus", 5f, 4f),
        DemoPlace("demo-clinic", "Demo Clinic", 2f, 5f),
        DemoPlace("demo-park", "Demo Park", 6f, 1f)
    )

    fun search(query: String): List<DemoPlace> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        if (q in setOf("demo", "all", "places")) return places.drop(1)
        return places.drop(1).filter { it.name.lowercase().contains(q) || it.id.removePrefix("demo-").contains(q) }
    }

    fun place(id: String?): DemoPlace? = places.firstOrNull { it.id == id }

    fun estimate(origin: DemoPlace, destination: DemoPlace, mode: TravelMode): RouteEstimate {
        require(origin.id != destination.id) { "Choose two different demo places." }
        val straight = hypot((destination.x - origin.x).toDouble(), (destination.y - origin.y).toDouble())
        val distance = (straight * 1.65).coerceAtLeast(1.0)
        val base = ceil(distance / mode.averageKph * 60.0).toInt().coerceAtLeast(4)
        val seed = (origin.id + destination.id).hashCode().toUInt().toLong()
        val traffic = when (mode) {
            TravelMode.CAR -> listOf(0, 6, 13)[(seed % 3).toInt()]
            TravelMode.MOTORCYCLE -> listOf(0, 3, 7)[(seed % 3).toInt()]
            TravelMode.TRANSIT -> listOf(2, 5, 10)[(seed % 3).toInt()]
            TravelMode.WALKING -> 0
        }
        val level = when {
            traffic >= 10 -> TrafficLevel.HEAVY
            traffic >= 4 -> TrafficLevel.MODERATE
            else -> TrafficLevel.LIGHT
        }
        return RouteEstimate(origin, destination, mode, distance, base, traffic, level, base + traffic)
    }

    /** Mirrors the prototype's travel + preparation + safety + congestion timing model. */
    fun departure(arriveAt: LocalDateTime, route: RouteEstimate, preparationMinutes: Int = 15,
                  safetyMinutes: Int = 10, weatherMinutes: Int = 0): DeparturePlan {
        require(preparationMinutes in 0..240 && safetyMinutes in 0..120 && weatherMinutes in 0..120)
        val leave = arriveAt.minusMinutes(route.etaMinutes.toLong() + safetyMinutes + weatherMinutes)
        return DeparturePlan(arriveAt, leave.minusMinutes(preparationMinutes.toLong()), route,
            preparationMinutes, safetyMinutes, weatherMinutes)
    }
}

object WeatherTravelAdvice {
    fun tips(snapshot: WeatherSnapshot?, date: LocalDate, nowMillis: Long): Set<WeatherTravelTip> {
        if (snapshot == null) return setOf(WeatherTravelTip.UNAVAILABLE)
        if (snapshot.isStale(nowMillis)) return setOf(WeatherTravelTip.STALE)
        val day = snapshot.daily.firstOrNull { runCatching { LocalDate.parse(it.date) }.getOrNull() == date }
            ?: return setOf(WeatherTravelTip.UNAVAILABLE)
        return buildSet {
            if (day.rainProbabilityPercent >= 55) add(WeatherTravelTip.UMBRELLA)
            if (day.maxC >= 34.0) add(WeatherTravelTip.WATER)
            if (day.rainProbabilityPercent in 35..54) add(WeatherTravelTip.EXTRA_TIME)
        }
    }

    fun extraMinutes(tips: Set<WeatherTravelTip>): Int =
        if (WeatherTravelTip.UMBRELLA in tips || WeatherTravelTip.EXTRA_TIME in tips) 10 else 0
}

object TravelConflictDetector {
    /** Task duration is not stored yet; a 30-minute window is used and shown as a conservative estimate. */
    fun conflicts(tasks: List<Task>, date: LocalDate, departAt: LocalDateTime, arriveAt: LocalDateTime): List<Task> {
        require(!arriveAt.isBefore(departAt))
        val weekBit = 1 shl (date.dayOfWeek.value - 1)
        val tripStart = departAt.minusMinutes(10)
        val tripEnd = arriveAt.plusMinutes(10)
        return tasks.filter { task ->
            if (task.done) return@filter false
            val applies = if (task.repeatDays == 0) task.startDate == date else
                task.startDate?.let { !date.isBefore(it) } == true && (task.repeatDays and weekBit) != 0
            if (!applies) return@filter false
            val taskStart = date.atTime(LocalTime.of(task.minute / 60, task.minute % 60))
            val taskEnd = taskStart.plusMinutes(30)
            taskStart.isBefore(tripEnd) && tripStart.isBefore(taskEnd)
        }.sortedBy { it.minute }
    }
}

object PreparationChecklist {
    fun forTitle(title: String): List<String> {
        val text = title.lowercase()
        return when {
            listOf("interview", "career", "job").any(text::contains) ->
                listOf("Review the role and your notes", "Keep ID and resume ready", "Check call or travel details")
            listOf("travel", "trip", "flight", "train").any(text::contains) ->
                listOf("Check tickets and identification", "Charge your phone", "Confirm the route and arrival time")
            listOf("gym", "workout", "exercise").any(text::contains) ->
                listOf("Pack workout clothes and water", "Check your planned start time")
            listOf("meeting", "client", "presentation").any(text::contains) ->
                listOf("Review the agenda", "Prepare notes and required files", "Allow time for the route")
            else -> listOf("Review the activity details", "Prepare what you need", "Allow time to get there")
        }
    }
}

data class DailyScheduleSummary(val total: Int, val completed: Int, val overdue: Int, val next: Task?) {
    companion object {
        fun from(tasks: List<Task>, nowMinute: Int): DailyScheduleSummary {
            val ordered = tasks.sortedBy { it.minute }
            return DailyScheduleSummary(
                ordered.size,
                ordered.count { it.done },
                ordered.count { !it.done && it.minute < nowMinute },
                ordered.firstOrNull { !it.done && it.minute >= nowMinute }
            )
        }
    }
}

object TravelIntent {
    private val query = Regex("""(?i)^\s*(?:how\s+long\s+to|route\s+to|traffic\s+to|travel\s+time\s+to)\s+(.+?)\s*[?.!]*\s*$""")
    fun destination(text: String): String? = query.matchEntire(text)?.groupValues?.get(1)?.trim()?.takeIf { it.length in 2..100 }
}