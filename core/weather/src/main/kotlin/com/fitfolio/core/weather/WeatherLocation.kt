package com.fitfolio.core.weather

import kotlinx.serialization.Serializable

/**
 * Coarse city-level location selected by the user (or default preset) for Open-Meteo forecasts.
 * FitFolio never requests `ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION`.
 */
@Serializable
data class WeatherLocation(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val country: String = "",
    val admin1: String = "",
) {
    init {
        require(name.isNotBlank()) { "Location name must not be blank" }
        require(latitude.isFinite() && latitude in -90.0..90.0) {
            "Location latitude out of range [-90, 90]: $latitude"
        }
        require(longitude.isFinite() && longitude in -180.0..180.0) {
            "Location longitude out of range [-180, 180]: $longitude"
        }
    }

    val displayLabel: String
        get() = listOf(name, admin1, country)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")

    companion object {
        val DEFAULT = WeatherLocation(
            name = "New Delhi",
            latitude = 28.6139,
            longitude = 77.2090,
            country = "India",
            admin1 = "Delhi",
        )

        val CURATED_PRESETS: List<WeatherLocation> = listOf(
            DEFAULT,
            WeatherLocation("Mumbai", 19.0760, 72.8777, "India", "Maharashtra"),
            WeatherLocation("Bengaluru", 12.9716, 77.5946, "India", "Karnataka"),
            WeatherLocation("London", 51.5074, -0.1278, "United Kingdom", "England"),
            WeatherLocation("New York", 40.7128, -74.0060, "United States", "New York"),
            WeatherLocation("Tokyo", 35.6762, 139.6503, "Japan", "Tokyo"),
            WeatherLocation("Seoul", 37.5665, 126.9780, "South Korea", "Seoul"),
        )
    }
}
