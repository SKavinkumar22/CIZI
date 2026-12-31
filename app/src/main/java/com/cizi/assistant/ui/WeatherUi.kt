package com.cizi.assistant.ui

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.cizi.assistant.R
import com.cizi.assistant.weather.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun MainActivity.weatherTextAction(parent: LinearLayout, text: String, click: () -> Unit) {
    label(parent, text, 13, ink, true, 2, weight = true, center = true).apply {
        minHeight = dp(48)
        setPadding(dp(4), dp(8), dp(4), dp(8))
        style(this, shape(tint(sub, 18), 16))
        setOnClickListener { if (isAttachedToWindow) click() }
    }
}

fun MainActivity.weatherScreen() {
    heading(R.string.weather)
    label(page, "Open-Meteo forecast. Requests only happen after consent and when you tap search or refresh.", 14, sub, gap = 6)
    if (model.weatherRequestsAllowed()) {
        action(page, R.string.weather_disable) {
            model.setWeatherRequestsAllowed(false)
            render(true)
        }
    } else {
        action(page, R.string.weather_enable, true) {
            dialog().setTitle(R.string.weather_consent_title).setMessage(R.string.weather_consent_body)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.weather_enable) { _, _ ->
                    model.setWeatherRequestsAllowed(true)
                    render(true)
                }.show()
        }
    }

    val selected = model.weatherLocation()
    if (selected == null) label(page, s(R.string.weather_no_location), 14, sub, gap = 8)
    else label(page, "${s(R.string.location)}: ${selected.name}", 16, accentColor, true, gap = 8)

    val saved = model.savedWeatherPlaces()
    if (saved.isNotEmpty()) {
        val savedCard = card(8)
        label(savedCard, "Saved places", 15, accentColor, true)
        saved.forEach { place ->
            val line = row(savedCard, 4)
            weatherTextAction(line, place.label) {
                model.setWeatherLocation(place.location)
                render(true)
            }
            weatherTextAction(line, "Remove") {
                dialog().setMessage("Remove the saved place ?${place.label}??")
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton("Remove") { _, _ -> model.removeWeatherPlace(place.label); render(true) }.show()
            }
        }
    }

    val locationCard = card(10)
    label(locationCard, s(R.string.weather_city_hint), 15, ink, true)
    val query = field(locationCard, R.string.weather_city_hint)
    action(locationCard, R.string.weather_search, false, 4) {
        if (!model.weatherRequestsAllowed()) {
            toastWeather(R.string.weather_error_consent)
        } else {
            val text = query.text?.toString().orEmpty().trim()
            if (text.length !in 2..120) query.error = s(R.string.weather_city_hint)
            else if (model.withWeather({ searchLocations(text, resources.configuration.locales[0].language) }) { result ->
                    result.onSuccess { matches ->
                        val labels = matches.map { it.name }.toTypedArray()
                        dialog().setTitle(R.string.weather_choose_location).setItems(labels) { _, index ->
                            model.setWeatherLocation(matches[index])
                            render(true)
                        }.setNegativeButton(R.string.cancel, null).show()
                    }.onFailure { toastWeather(weatherErrorString(it)) }
                }) render(true)
            else toastWeather(R.string.loading)
        }
    }
    action(locationCard, R.string.weather_use_location, false, 4) { requestWeatherLocation(explicitlyRequested = true) }
    if (selected?.name == "Current location") action(locationCard, R.string.weather_identify_location, false, 4) {
        val travelPrefs = getSharedPreferences("cizi.travel.offline", android.content.Context.MODE_PRIVATE)
        val travelKeys = com.cizi.assistant.security.EncryptedTravelCredentialStore(applicationContext)
        val key = runCatching { travelKeys.load() }.getOrNull()
        if (!travelPrefs.getBoolean("travel_external_allowed", false) || key == null) {
            toastWeather(R.string.weather_identify_requires_travel)
        } else if (model.withTravel({
            com.cizi.assistant.travel.GeoapifyTravelClient(key).reverseGeocode(selected.latitude, selected.longitude)
        }) { result ->
            result.onSuccess { place ->
                model.setWeatherLocation(selected.copy(name = place.name))
                render(true)
            }.onFailure { android.widget.Toast.makeText(this, it.message ?: s(R.string.weather_error_invalid), android.widget.Toast.LENGTH_LONG).show() }
        }) render(true) else android.widget.Toast.makeText(this, R.string.loading, android.widget.Toast.LENGTH_SHORT).show()
    }
    if (selected != null) {
        val saveRow = row(locationCard, 4)
        listOf("Home", "Office", "Frequent").forEach { name ->
            weatherTextAction(saveRow, "Save $name") {
                runCatching { model.saveWeatherPlace(name, selected) }
                    .onSuccess { render(true) }
                    .onFailure { toastWeather(R.string.weather_error_invalid) }
            }
        }
    }
    if (selected != null) action(locationCard, R.string.weather_clear_location, false, 4) {
        dialog().setMessage(R.string.weather_clear_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.weather_clear_location) { _, _ ->
                model.clearWeatherLocation()
                render(true)
            }.show()
    }

    val canRefresh = model.weatherRequestsAllowed() && selected != null
    action(page, R.string.weather_refresh, true, 10) {
        if (!model.weatherRequestsAllowed()) toastWeather(R.string.weather_error_consent)
        else if (model.weatherLocation() == null) toastWeather(R.string.weather_error_location)
        else if (model.withWeather({ refresh() }) { result ->
                result.onSuccess { render() }.onFailure { toastWeather(weatherErrorString(it)) }
            }) render(true)
        else toastWeather(R.string.loading)
    }.apply { isEnabled = canRefresh && !model.weatherBusy(); alpha = if (isEnabled) 1f else .48f }
    if (model.weatherBusy()) label(page, s(R.string.weather_loading), 14, accentColor, gap = 6)

    val forecast = model.weatherSnapshot()
    if (forecast == null) {
        val empty = card(14)
        label(empty, s(R.string.weather_no_data), 15, sub)
    } else {
        val current = card(14)
        label(current, s(R.string.weather_current), 18, ink, true)
        label(current, forecast.location.name, 14, accentColor, true, gap = 5)
        label(current, s(R.string.weather_summary, forecast.current.temperatureC.toInt(), s(conditionString(forecast.current.weatherCode))), 22, ink, true, gap = 8)
        val rain = forecast.current.rainProbabilityPercent?.let { "$it%" } ?: s(R.string.weather_rain_unknown)
        label(current, s(R.string.weather_details, forecast.current.humidityPercent, rain, forecast.current.windKmh.toInt()), 14, sub, gap = 5)
        label(current, "${s(R.string.precipitation)}: ${String.format(java.util.Locale.US, "%.1f", forecast.current.rainMm)} mm", 13, sub, gap = 4)
        label(current, s(R.string.weather_updated, weatherTimestamp(forecast.updatedAtEpochMillis)), 13, sub, gap = 8)
        if (forecast.isStale(System.currentTimeMillis())) label(current, s(R.string.weather_stale), 13, amber, true, gap = 4)

        val tips = WeatherAdvice.from(forecast)
        if (tips.isNotEmpty()) {
            val advice = card(10)
            label(advice, s(R.string.weather_advice), 16, accentColor, true)
            tips.forEach { label(advice, "• " + s(tipString(it)), 14, ink, gap = 4) }
        }

        val hourly = card(10)
        label(hourly, s(R.string.weather_hourly), 17, ink, true)
        forecast.hourly.take(12).forEach { item ->
            label(hourly, s(R.string.weather_hour_row, item.time.substringAfter('T'), item.temperatureC.toInt(), item.humidityPercent, item.rainProbabilityPercent, item.windKmh.toInt()), 13, sub, gap = 4)
        }

        val weekly = card(10)
        label(weekly, s(R.string.weather_week), 17, ink, true)
        forecast.daily.forEach { item ->
            label(weekly, s(R.string.weather_day_row, item.date, item.minC.toInt(), item.maxC.toInt(), item.rainProbabilityPercent, item.rainMm), 13, sub, gap = 5)
        }
    }
    label(page, s(R.string.weather_attribution), 12, sub, gap = 12, center = true)
}

fun MainActivity.weatherConversationReply(snapshot: WeatherSnapshot?, question: String? = null): String {
    if (snapshot == null) return s(R.string.weather_chat_empty)
    val current = snapshot.current
    val tomorrow = snapshot.daily.getOrNull(1)
    val reply = buildString {
        if (question != null && WeatherIntent.isTomorrowQuestion(question) && tomorrow != null) {
            append(s(R.string.weather_chat_tomorrow, snapshot.location.name, tomorrow.minC.toInt(), tomorrow.maxC.toInt(), tomorrow.rainProbabilityPercent))
            if (snapshot.isStale(System.currentTimeMillis())) append(s(R.string.weather_chat_stale))
            return@buildString
        }
        append(s(R.string.weather_chat_summary, snapshot.location.name, current.temperatureC.toInt(),
            s(conditionString(current.weatherCode)), current.humidityPercent, current.windKmh.toInt()))
        current.rainProbabilityPercent?.let { append(s(R.string.weather_chat_rain, it)) }
        if (snapshot.isStale(System.currentTimeMillis())) append(s(R.string.weather_chat_stale))
    }
    return reply
}
fun MainActivity.weatherContextCard(parent: LinearLayout, date: LocalDate = LocalDate.now()) {
    val card = (layoutInflater.inflate(R.layout.card, parent, false) as LinearLayout).apply {
        background = glass(violet)
        elevation = dp(2).toFloat()
    }
    val forecast = model.weatherSnapshot()
    label(card, s(R.string.weather), 16, accentColor, true)
    if (forecast == null) {
        label(card, s(R.string.weather_no_data), 14, sub, gap = 4)
    } else {
        val day = forecast.daily.firstOrNull { it.date == date.toString() }
        val rain = day?.rainProbabilityPercent ?: forecast.current.rainProbabilityPercent
        val summary = if (day == null) {
            s(R.string.weather_summary, forecast.current.temperatureC.toInt(), s(conditionString(forecast.current.weatherCode)))
        } else s(R.string.weather_day_row, day.date, day.minC.toInt(), day.maxC.toInt(), day.rainProbabilityPercent, day.rainMm)
        label(card, summary, 14, ink, true, gap = 4)
        if (rain != null) label(card, "${s(R.string.rain_probability)}: $rain%", 13, sub, gap = 3)
        val tips = WeatherAdvice.from(forecast)
        tips.firstOrNull()?.let { label(card, s(tipString(it)), 13, sub, gap = 4) }
        if (forecast.isStale(System.currentTimeMillis())) label(card, s(R.string.weather_stale), 12, amber, true, gap = 4)
    }
    style(card, glass(violet))
    card.minimumHeight = dp(64)
    card.isClickable = true
    card.contentDescription = s(R.string.weather)
    card.setOnClickListener { open(com.cizi.assistant.domain.Screen.WEATHER) }
    put(parent, card, gap = 8)
}

fun MainActivity.weatherErrorString(error: Throwable): Int = when ((error as? WeatherFailure)?.kind) {
    WeatherFailureKind.CONSENT_REQUIRED -> R.string.weather_error_consent
    WeatherFailureKind.LOCATION_REQUIRED -> R.string.weather_error_location
    WeatherFailureKind.INVALID_QUERY -> R.string.weather_city_hint
    WeatherFailureKind.NO_RESULTS -> R.string.weather_error_no_results
    WeatherFailureKind.NETWORK -> R.string.weather_error_network
    WeatherFailureKind.HTTP -> R.string.weather_error_http
    WeatherFailureKind.INVALID_RESPONSE, null -> R.string.weather_error_invalid
}

private fun MainActivity.conditionString(code: Int) = when (weatherCondition(code)) {
    WeatherCondition.CLEAR -> R.string.weather_condition_clear
    WeatherCondition.PARTLY_CLOUDY -> R.string.weather_condition_partly_cloudy
    WeatherCondition.CLOUDY -> R.string.weather_condition_cloudy
    WeatherCondition.FOG -> R.string.weather_condition_fog
    WeatherCondition.RAIN -> R.string.weather_condition_rain
    WeatherCondition.SNOW -> R.string.weather_condition_snow
    WeatherCondition.THUNDER -> R.string.weather_condition_thunder
    WeatherCondition.UNKNOWN -> R.string.weather_condition_unknown
}

private fun tipString(tip: WeatherTip) = when (tip) {
    WeatherTip.UMBRELLA -> R.string.weather_tip_umbrella
    WeatherTip.RAINCOAT -> R.string.weather_tip_raincoat
    WeatherTip.WATER -> R.string.weather_tip_water
}

private fun MainActivity.weatherTimestamp(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("d MMM, HH:mm", resources.configuration.locales[0]))

private fun MainActivity.toastWeather(id: Int) = android.widget.Toast.makeText(this, id, android.widget.Toast.LENGTH_LONG).show()