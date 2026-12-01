package com.fitfolio.core.weather

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-private preference store for the user's selected coarse city.
 */
interface WeatherLocationStore {
    val selectedLocation: StateFlow<WeatherLocation>
    fun getSelectedLocation(): WeatherLocation
    fun setSelectedLocation(location: WeatherLocation)
}

@Singleton
class SharedPreferencesWeatherLocationStore @Inject constructor(
    @ApplicationContext context: Context,
) : WeatherLocationStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _selectedLocation = MutableStateFlow(readFromPrefs())
    override val selectedLocation: StateFlow<WeatherLocation> = _selectedLocation.asStateFlow()

    override fun getSelectedLocation(): WeatherLocation = _selectedLocation.value

    override fun setSelectedLocation(location: WeatherLocation) {
        val sanitized = WeatherLocation(
            name = sanitizeLocationText(location.name, fallback = WeatherLocation.DEFAULT.name),
            latitude = location.latitude,
            longitude = location.longitude,
            country = sanitizeLocationText(location.country),
            admin1 = sanitizeLocationText(location.admin1),
        )
        prefs.edit()
            .putString(KEY_NAME, sanitized.name)
            .putString(KEY_LAT, sanitized.latitude.toString())
            .putString(KEY_LON, sanitized.longitude.toString())
            .putString(KEY_COUNTRY, sanitized.country)
            .putString(KEY_ADMIN1, sanitized.admin1)
            .apply()
        _selectedLocation.value = sanitized
    }

    private fun readFromPrefs(): WeatherLocation {
        val name = prefs.getString(KEY_NAME, null)?.trim().orEmpty()
        val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull()
        val lon = prefs.getString(KEY_LON, null)?.toDoubleOrNull()
        val country = prefs.getString(KEY_COUNTRY, "").orEmpty()
        val admin1 = prefs.getString(KEY_ADMIN1, "").orEmpty()
        if (name.isBlank() || lat == null || lon == null) {
            return WeatherLocation.DEFAULT
        }
        return runCatching {
            WeatherLocation(
                name = sanitizeLocationText(name, fallback = WeatherLocation.DEFAULT.name),
                latitude = lat,
                longitude = lon,
                country = sanitizeLocationText(country),
                admin1 = sanitizeLocationText(admin1),
            )
        }.getOrDefault(WeatherLocation.DEFAULT)
    }

    private fun sanitizeLocationText(raw: String, fallback: String = ""): String =
        raw.filterNot { it.isISOControl() }
            .trim()
            .take(MAX_TEXT_LEN)
            .ifBlank { fallback }

    companion object {
        const val PREFS_NAME = "fitfolio_weather_prefs"
        private const val KEY_NAME = "city_name"
        private const val KEY_LAT = "city_lat"
        private const val KEY_LON = "city_lon"
        private const val KEY_COUNTRY = "city_country"
        private const val KEY_ADMIN1 = "city_admin1"
        private const val MAX_TEXT_LEN = 80
    }
}
