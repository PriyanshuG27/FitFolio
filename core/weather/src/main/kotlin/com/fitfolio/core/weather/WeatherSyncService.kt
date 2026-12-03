package com.fitfolio.core.weather

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

enum class WeatherSyncSource {
    CACHE_FRESH,
    NETWORK_REFRESHED,
    OFFLINE_CACHE_FALLBACK,
    OFFLINE_DEFAULT_FALLBACK,
}

data class WeatherSyncResult(
    val weather: WeatherContext,
    val location: WeatherLocation,
    val source: WeatherSyncSource,
    val isStale: Boolean,
    val errorMessage: String? = null,
)

data class WeeklyWeatherSyncResult(
    val forecasts: List<DailyWeatherForecast>,
    val location: WeatherLocation,
    val source: WeatherSyncSource,
    val isStale: Boolean,
    val errorMessage: String? = null,
)

/**
 * 6-hour cached weather coordinator backed by Room (`weather_cache`, `daily_weather_cache`)
 * and [OpenMeteoClient].
 */
interface WeatherRepository {
    val selectedLocation: StateFlow<WeatherLocation>
    fun observeWeather(): Flow<WeatherContext?>
    fun presetCities(): List<WeatherLocation>
    fun isCacheStale(weather: WeatherContext?, nowEpochMs: Long = System.currentTimeMillis()): Boolean
    suspend fun syncIfStale(forceRefresh: Boolean = false): WeatherSyncResult
    suspend fun selectLocationAndRefresh(location: WeatherLocation): WeatherSyncResult
    suspend fun searchCities(query: String): Result<List<WeatherLocation>>

    fun observeWeeklyForecast(): Flow<List<DailyWeatherForecast>> = flowOf(emptyList())
    fun isWeeklyCacheStale(
        forecasts: List<DailyWeatherForecast>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean = true

    suspend fun syncWeeklyForecastIfStale(forceRefresh: Boolean = false): WeeklyWeatherSyncResult =
        WeeklyWeatherSyncResult(
            forecasts = emptyList(),
            location = selectedLocation.value,
            source = WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK,
            isStale = true,
        )
}

@Singleton
class WeatherSyncService internal constructor(
    private val wardrobeRepository: WardrobeRepository,
    private val openMeteoClient: OpenMeteoClient,
    private val locationStore: WeatherLocationStore,
    private val ttlMs: Long,
    private val clockMs: () -> Long,
) : WeatherRepository {

    @Inject
    constructor(
        wardrobeRepository: WardrobeRepository,
        openMeteoClient: OpenMeteoClient,
        locationStore: WeatherLocationStore,
    ) : this(
        wardrobeRepository = wardrobeRepository,
        openMeteoClient = openMeteoClient,
        locationStore = locationStore,
        ttlMs = DEFAULT_CACHE_TTL_MS,
        clockMs = System::currentTimeMillis,
    )

    private val syncMutex = Mutex()
    private val weeklySyncMutex = Mutex()

    override val selectedLocation: StateFlow<WeatherLocation>
        get() = locationStore.selectedLocation

    override fun observeWeather(): Flow<WeatherContext?> = wardrobeRepository.observeWeather()

    override fun observeWeeklyForecast(): Flow<List<DailyWeatherForecast>> =
        wardrobeRepository.observeWeeklyForecastCache()

    override fun presetCities(): List<WeatherLocation> = WeatherLocation.CURATED_PRESETS

    override fun isCacheStale(weather: WeatherContext?, nowEpochMs: Long): Boolean {
        if (weather == null || weather.fetchedAtEpochMs <= 0L) return true
        val ageMs = nowEpochMs - weather.fetchedAtEpochMs
        return ageMs < 0L || ageMs >= ttlMs
    }

    override fun isWeeklyCacheStale(
        forecasts: List<DailyWeatherForecast>,
        nowEpochMs: Long,
    ): Boolean {
        if (forecasts.isEmpty()) return true
        val fetchedEpochMs = forecasts.minOf { it.fetchedEpochMs }
        if (fetchedEpochMs <= 0L) return true
        val ageMs = nowEpochMs - fetchedEpochMs
        return ageMs < 0L || ageMs >= ttlMs
    }

    override suspend fun syncIfStale(forceRefresh: Boolean): WeatherSyncResult = syncMutex.withLock {
        val location = locationStore.getSelectedLocation()
        val now = clockMs()
        val cached = runCatching { wardrobeRepository.getWeather() }.getOrNull()

        if (!forceRefresh && cached != null && !isCacheStale(cached, now)) {
            return@withLock WeatherSyncResult(
                weather = cached,
                location = location,
                source = WeatherSyncSource.CACHE_FRESH,
                isStale = false,
            )
        }

        return@withLock try {
            val fresh = openMeteoClient.fetchForecast(location)
            wardrobeRepository.saveWeather(fresh)
            WeatherSyncResult(
                weather = fresh,
                location = location,
                source = WeatherSyncSource.NETWORK_REFRESHED,
                isStale = false,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val message = redactErrorMessage(t)
            if (cached != null) {
                WeatherSyncResult(
                    weather = cached,
                    location = location,
                    source = WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                    isStale = true,
                    errorMessage = message,
                )
            } else {
                WeatherSyncResult(
                    weather = WeatherContext(fetchedAtEpochMs = 0L),
                    location = location,
                    source = WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK,
                    isStale = true,
                    errorMessage = message,
                )
            }
        }
    }

    override suspend fun syncWeeklyForecastIfStale(forceRefresh: Boolean): WeeklyWeatherSyncResult =
        weeklySyncMutex.withLock {
            val location = locationStore.getSelectedLocation()
            val now = clockMs()
            val cached = runCatching { wardrobeRepository.getWeeklyForecastCache() }.getOrDefault(emptyList())

            if (!forceRefresh && !isWeeklyCacheStale(cached, now)) {
                return@withLock WeeklyWeatherSyncResult(
                    forecasts = cached,
                    location = location,
                    source = WeatherSyncSource.CACHE_FRESH,
                    isStale = false,
                )
            }

            val fetchResult = openMeteoClient.fetchWeeklyForecast(location.latitude, location.longitude)
            val fresh = fetchResult.getOrNull()
            if (fresh != null) {
                wardrobeRepository.saveWeeklyForecastCache(fresh)
                return@withLock WeeklyWeatherSyncResult(
                    forecasts = fresh,
                    location = location,
                    source = WeatherSyncSource.NETWORK_REFRESHED,
                    isStale = false,
                )
            }

            val error = fetchResult.exceptionOrNull() ?: IllegalStateException("Weekly forecast fetch failed")
            if (error is CancellationException) throw error
            val message = redactErrorMessage(error)
            return@withLock if (cached.isNotEmpty()) {
                WeeklyWeatherSyncResult(
                    forecasts = cached,
                    location = location,
                    source = WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                    isStale = true,
                    errorMessage = message,
                )
            } else {
                WeeklyWeatherSyncResult(
                    forecasts = emptyList(),
                    location = location,
                    source = WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK,
                    isStale = true,
                    errorMessage = message,
                )
            }
        }

    override suspend fun selectLocationAndRefresh(location: WeatherLocation): WeatherSyncResult {
        locationStore.setSelectedLocation(location)
        runCatching { wardrobeRepository.saveWeeklyForecastCache(emptyList()) }
        return syncIfStale(forceRefresh = true)
    }

    override suspend fun searchCities(query: String): Result<List<WeatherLocation>> =
        try {
            Result.success(openMeteoClient.searchCities(query))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(redactErrorMessage(t)))
        }

    private fun redactErrorMessage(t: Throwable): String = when (t) {
        is WeatherSecurityException -> "Blocked unsafe weather response."
        is WeatherValidationException -> "Weather service returned invalid data; using cached weather."
        is WeatherNetworkException -> "Offline or weather service unreachable; using cached weather."
        else -> "Unable to refresh weather; using cached weather."
    }

    companion object {
        const val DEFAULT_CACHE_TTL_MS = 6L * 3600L * 1000L
    }
}
