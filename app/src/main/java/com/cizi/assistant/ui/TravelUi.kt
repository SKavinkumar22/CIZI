package com.cizi.assistant.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.cizi.assistant.R
import com.cizi.assistant.alerts.AlertScheduler
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import com.cizi.assistant.planner.PlanSnapshot
import com.cizi.assistant.travel.DailyScheduleSummary
import com.cizi.assistant.travel.DemoPlace
import com.cizi.assistant.travel.OfflineDemoTravelProvider
import com.cizi.assistant.travel.PreparationChecklist
import com.cizi.assistant.travel.RouteEstimate
import com.cizi.assistant.travel.TravelConflictDetector
import com.cizi.assistant.travel.TravelMode
import com.cizi.assistant.travel.WeatherTravelAdvice
import com.cizi.assistant.travel.WeatherTravelTip
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private const val TRAVEL_PREFS = "cizi.travel.offline"
private const val DESTINATION_KEY = "destination"
private const val MODE_KEY = "mode"

private sealed interface DepartureSave {
    data class Conflict(val tasks: List<Task>) : DepartureSave
    data object Duplicate : DepartureSave
    data class Saved(val task: Task, val snapshot: PlanSnapshot) : DepartureSave
}

fun MainActivity.travelScreen() {
    val prefs = getSharedPreferences(TRAVEL_PREFS, android.content.Context.MODE_PRIVATE)
    val keys = com.cizi.assistant.security.EncryptedTravelCredentialStore(applicationContext)
    val saved = model.savedWeatherPlaces()
    val active = model.weatherLocation()
    val origins = (saved + listOfNotNull(active?.let { com.cizi.assistant.weather.SavedWeatherPlace("Selected", it) }))
        .distinctBy { Triple(it.label, it.location.latitude, it.location.longitude) }
    val origin = origins.firstOrNull { it.label == prefs.getString("origin_label", null) } ?: origins.firstOrNull()
    origin?.let { prefs.edit().putString("origin_label", it.label).apply() }
    val name = prefs.getString("dest_name", null)
    val lat = prefs.getString("dest_lat", null)?.toDoubleOrNull()
    val lon = prefs.getString("dest_lon", null)?.toDoubleOrNull()
    val destination = if (name != null && lat != null && lon != null)
        runCatching { com.cizi.assistant.travel.TravelPlace(name, lat, lon) }.getOrNull() else null
    var mode = runCatching { TravelMode.valueOf(prefs.getString(MODE_KEY, TravelMode.CAR.name)!!) }.getOrDefault(TravelMode.CAR)

    heading(R.string.travel)
    label(page, "Real destinations and routes require your Geoapify key and an explicit request. CIZI does not show simulated route results.", 14, sub, gap = 5)
    label(page, "Live traffic incidents are not provided here. Public transit uses Geoapify's approximated mode.", 13, amber, gap = 4)

    val keyCard = card(8)
    label(keyCard, "Geoapify routing key", 15, ink, true)
    label(keyCard, if (keys.isConfigured()) "Encrypted on this device." else "A free Geoapify account/key is required; CIZI does not include one.", 13, sub, gap = 4)
    if (!keys.isConfigured()) {
        val input = field(keyCard, R.string.ai_enter_key).apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        action(keyCard, R.string.save, true, 4) {
            runCatching { keys.save(input.text?.toString().orEmpty()) }.onSuccess { input.text?.clear(); render(true) }
                .onFailure { input.error = "Provider key is invalid." }
        }
    } else action(keyCard, R.string.remove, false, 4) {
        dialog().setMessage("Remove the encrypted Geoapify key from this device?").setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.remove) { _, _ -> keys.clear(); render(true) }.show()
    }

    if (!prefs.getBoolean("travel_external_allowed", false)) action(page, R.string.travel_enable_requests, true, 8) {
        dialog().setTitle(R.string.travel_consent_title).setMessage(R.string.travel_consent_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.travel_enable_requests) { _, _ -> prefs.edit().putBoolean("travel_external_allowed", true).apply(); render(true) }.show()
    } else action(page, R.string.travel_disable_requests, false, 8) { prefs.edit().putBoolean("travel_external_allowed", false).apply(); render(true) }

    val originCard = card(8)
    label(originCard, "Route origin", 15, accentColor, true)
    if (origin == null) {
        label(originCard, "Choose a manual location in Weather or save Home, Office, or a frequent place. GPS is requested only from the Weather action.", 13, sub, gap = 4)
        action(originCard, R.string.weather) { open(com.cizi.assistant.domain.Screen.WEATHER) }
    } else {
        label(originCard, "${origin.label}: ${origin.location.name}", 14, ink, gap = 4)
        if (origins.size > 1) action(originCard, R.string.travel_change_origin, false, 4) {
            dialog().setTitle(R.string.travel_change_origin).setItems(origins.map { "${it.label}: ${it.location.name}" }.toTypedArray()) { _, i ->
                prefs.edit().putString("origin_label", origins[i].label).apply(); render(true)
            }.show()
        }
    }

    val destinationCard = card(8)
    label(destinationCard, "Destination", 15, accentColor, true)
    val query = field(destinationCard, R.string.travel_search_hint)
    action(destinationCard, R.string.travel_search, false, 4) {
        if (!prefs.getBoolean("travel_external_allowed", false) || !keys.isConfigured()) {
            Toast.makeText(this, R.string.travel_enable_first, Toast.LENGTH_LONG).show()
        } else if (query.text?.toString()?.trim().orEmpty().length < 2) query.error = s(R.string.travel_search_hint)
        else if (!model.withTravel({ com.cizi.assistant.travel.GeoapifyTravelClient(requireNotNull(keys.load())).search(query.text.toString()) }) { result ->
            result.onSuccess { matches ->
                if (matches.isEmpty()) Toast.makeText(this, R.string.travel_no_results, Toast.LENGTH_LONG).show()
                else dialog().setTitle(R.string.travel_choose_destination).setItems(matches.map { it.name }.toTypedArray()) { _, i ->
                    val place = matches[i]
                    prefs.edit().putString("dest_name", place.name).putString("dest_lat", place.latitude.toString()).putString("dest_lon", place.longitude.toString()).apply()
                    render(true)
                }.setNegativeButton(R.string.cancel, null).show()
            }.onFailure { Toast.makeText(this, it.message ?: s(R.string.travel_provider_error), Toast.LENGTH_LONG).show() }
        }) Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show()
    }
    if (destination != null) label(destinationCard, destination.name, 14, ink, true, gap = 4)

    val modeCard = card(8)
    label(modeCard, "${s(R.string.travel_mode)}: ${s(modeString(mode))}", 15, ink, true)
    action(modeCard, R.string.travel_mode, false, 4) {
        val modes = TravelMode.entries.toTypedArray()
        choose(R.string.travel_mode, modes.map { s(modeString(it)) }.toTypedArray(), modes.indexOf(mode)) { i ->
            mode = modes[i]; prefs.edit().putString(MODE_KEY, mode.name).apply(); render(true)
        }
    }
    action(modeCard, if (model.travelBusy()) R.string.loading else R.string.travel_calculate, true, 4) {
        if (!prefs.getBoolean("travel_external_allowed", false) || !keys.isConfigured()) Toast.makeText(this, R.string.travel_enable_first, Toast.LENGTH_LONG).show()
        else if (origin == null || destination == null) Toast.makeText(this, R.string.travel_need_points, Toast.LENGTH_LONG).show()
        else if (!model.withTravel({
            com.cizi.assistant.travel.GeoapifyTravelClient(requireNotNull(keys.load())).route(
                com.cizi.assistant.travel.TravelPlace(origin.location.name, origin.location.latitude, origin.location.longitude), destination, mode)
        }) { result -> result.onSuccess { route ->
            if (state.screen != com.cizi.assistant.domain.Screen.TRAVEL || isDestroyed) return@onSuccess
            page.findViewWithTag<View>("cizi-live-route-result")?.let(page::removeView)
            val card = card(8).apply { tag = "cizi-live-route-result" }
            label(card, "${String.format(java.util.Locale.US, "%.1f", route.distanceKm)} km ? about ${route.durationMinutes} min", 16, ink, true)
            label(card, s(R.string.travel_no_live_traffic), 13, amber, gap = 4)
            if (mode == TravelMode.TRANSIT) label(card, s(R.string.travel_transit_approx), 13, sub, gap = 3)
            val from = DemoPlace("provider-origin", route.origin.name, route.origin.longitude.toFloat(), route.origin.latitude.toFloat())
            val to = DemoPlace("provider-destination", route.destination.name, route.destination.longitude.toFloat(), route.destination.latitude.toFloat())
            val estimate = RouteEstimate(from, to, mode, route.distanceKm, route.durationMinutes, 0,
                com.cizi.assistant.travel.TrafficLevel.MODERATE, route.durationMinutes, isSynthetic = false)
            action(card, R.string.travel_plan_departure, true, 4) { pickArrival(to, mode, estimate) }
            action(card, R.string.open_navigation, false, 4) {
                val travelMode = when (mode) { TravelMode.TRANSIT -> "transit"; TravelMode.WALKING -> "walking"; else -> "driving" }
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${route.destination.latitude},${route.destination.longitude}&travelmode=$travelMode")))
            }
        }.onFailure { Toast.makeText(this, it.message ?: s(R.string.travel_provider_error), Toast.LENGTH_LONG).show() } })
            Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show()
    }.apply { isEnabled = !model.travelBusy(); alpha = if (isEnabled) 1f else .48f }

    val forecast = model.weatherSnapshot()
    if (forecast == null) label(page, s(R.string.travel_weather_unavailable), 13, sub, gap = 8)
    else if (forecast.isStale(System.currentTimeMillis())) label(page, s(R.string.travel_stale), 13, amber, true, gap = 8)
    else WeatherTravelAdvice.tips(forecast, LocalDate.now(), System.currentTimeMillis()).forEach { tip ->
        when (tip) {
            WeatherTravelTip.UMBRELLA, WeatherTravelTip.EXTRA_TIME -> label(page, s(R.string.travel_rain_tip), 13, amber, true, gap = 3)
            WeatherTravelTip.WATER -> label(page, s(R.string.travel_heat_tip), 13, amber, true, gap = 3)
            else -> Unit
        }
    }
}

private fun MainActivity.modeString(mode: TravelMode): Int = when (mode) {
    TravelMode.CAR -> R.string.travel_driving
    TravelMode.MOTORCYCLE -> R.string.travel_motorcycle
    TravelMode.TRANSIT -> R.string.travel_transit
    TravelMode.WALKING -> R.string.travel_walking
}

private fun MainActivity.trafficString(level: com.cizi.assistant.travel.TrafficLevel): Int = when (level) {
    com.cizi.assistant.travel.TrafficLevel.LIGHT -> R.string.travel_traffic_light
    com.cizi.assistant.travel.TrafficLevel.MODERATE -> R.string.travel_traffic_moderate
    com.cizi.assistant.travel.TrafficLevel.HEAVY -> R.string.travel_traffic_heavy
}

private fun MainActivity.pickArrival(destination: DemoPlace, mode: TravelMode, route: RouteEstimate) {
    val today = LocalDate.now()
    DatePickerDialog(this, { _, year, month, day ->
        TimePickerDialog(this, { _, hour, minute ->
            val arriveAt = LocalDateTime.of(LocalDate.of(year, month + 1, day), LocalTime.of(hour, minute))
            if (!arriveAt.isAfter(LocalDateTime.now())) {
                Toast.makeText(this, R.string.travel_arrival, Toast.LENGTH_LONG).show()
                return@TimePickerDialog
            }
            val advice = WeatherTravelAdvice.tips(model.weatherSnapshot(), arriveAt.toLocalDate(), System.currentTimeMillis())
            val weatherMinutes = WeatherTravelAdvice.extraMinutes(advice)
            val plan = OfflineDemoTravelProvider.departure(arriveAt, route,
                preparationMinutes = 15, safetyMinutes = 10, weatherMinutes = weatherMinutes)
            val message = buildString {
                append(s(R.string.travel_departure_summary, time(plan.departAt.hour * 60 + plan.departAt.minute),
                    plan.preparationMinutes, route.etaMinutes, plan.safetyMinutes, plan.weatherMinutes))
                if (WeatherTravelTip.STALE in advice) append("\n").append(s(R.string.travel_stale))
                if (WeatherTravelTip.UMBRELLA in advice) append("\n").append(s(R.string.travel_rain_tip))
                if (WeatherTravelTip.WATER in advice) append("\n").append(s(R.string.travel_heat_tip))
            }
            dialog().setTitle(R.string.travel_plan_departure).setMessage(message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.travel_plan_departure) { _, _ ->
                    saveDeparture(plan, destination, allowConflict = false)
                }.show()
        }, 9, 0, android.text.format.DateFormat.is24HourFormat(this)).show()
    }, today.year, today.monthValue - 1, today.dayOfMonth).show()
}

private fun MainActivity.saveDeparture(plan: com.cizi.assistant.travel.DeparturePlan,
                                       destination: DemoPlace, allowConflict: Boolean) {
    val date = plan.departAt.toLocalDate()
    val minute = plan.departAt.hour * 60 + plan.departAt.minute
    val title = s(R.string.travel_leave_for, destination.name)
    model.withPlan({
        val snapshot = load()
        val existing = snapshot.tasks.filter { task ->
            if (task.repeatDays == 0) task.startDate == date && !task.done
            else task.startDate != null && !date.isBefore(task.startDate) &&
                (task.repeatDays and (1 shl (date.dayOfWeek.value - 1))) != 0 &&
                (task.id to date) !in snapshot.completed
        }
        val conflict = TravelConflictDetector.conflicts(existing, date, plan.departAt, plan.arriveAt)
        if (conflict.isNotEmpty() && !allowConflict) return@withPlan DepartureSave.Conflict(conflict)
        if (snapshot.tasks.any { it.startDate == date && it.minute == minute && it.title.equals(title, true) })
            return@withPlan DepartureSave.Duplicate
        val saved = saveTask(Task(title, minute, Rank.HIGH, startDate = date, remindBefore = 10))
        DepartureSave.Saved(saved, load())
    }) { outcome ->
        if (outcome.isFailure) {
            Toast.makeText(this, R.string.plan_save_error, Toast.LENGTH_LONG).show()
            return@withPlan
        }
        when (val result = outcome.getOrThrow()) {
            is DepartureSave.Conflict -> {
                val first = result.tasks.first()
                dialog().setTitle(R.string.travel_plan_departure)
                    .setMessage(s(R.string.travel_conflict, first.title))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.travel_add_anyway) { _, _ ->
                        saveDeparture(plan, destination, allowConflict = true)
                    }.show()
            }
            DepartureSave.Duplicate -> Toast.makeText(this, R.string.travel_duplicate, Toast.LENGTH_LONG).show()
            is DepartureSave.Saved -> {
                state.installPlan(result.snapshot.tasks, result.snapshot.completed, result.snapshot.alarms)
                state.day = date
                AlertScheduler.task(this, result.task, result.snapshot.completed)
                requestAlertPermissionIfNeeded()
                Toast.makeText(this, R.string.travel_saved, Toast.LENGTH_LONG).show()
                if (!isDestroyed) render(true)
            }
        }
    }
}