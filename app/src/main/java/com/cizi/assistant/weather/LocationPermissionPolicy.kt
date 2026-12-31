package com.cizi.assistant.weather

internal enum class LocationPermissionDecision {
    IGNORE,
    ACQUIRE,
    REQUEST_PERMISSION
}

internal object LocationPermissionPolicy {
    fun providerCandidates(fineGranted: Boolean, gpsEnabled: Boolean, networkEnabled: Boolean): List<String> = buildList {
        if (fineGranted && gpsEnabled) add("gps")
        if (networkEnabled) add("network")
    }

    fun decide(
        explicitUserAction: Boolean,
        weatherScreenVisible: Boolean,
        activityResumed: Boolean,
        fineGranted: Boolean,
        coarseGranted: Boolean
    ): LocationPermissionDecision {
        if (!explicitUserAction || !weatherScreenVisible || !activityResumed) {
            return LocationPermissionDecision.IGNORE
        }
        return if (fineGranted || coarseGranted) {
            LocationPermissionDecision.ACQUIRE
        } else {
            LocationPermissionDecision.REQUEST_PERMISSION
        }
    }
}