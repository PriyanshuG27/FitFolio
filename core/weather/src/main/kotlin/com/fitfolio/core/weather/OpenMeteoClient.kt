package com.fitfolio.core.weather

import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class WeatherSecurityException(message: String, cause: Throwable? = null) :
    SecurityException(message, cause)

class WeatherValidationException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

class WeatherNetworkException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Hardened HTTPS-only Open-Meteo client enforcing strict host allowlisting,
 * no redirects, bounded streaming reads (<= 256 KB), and strict numeric bounds validation.
 */
class OpenMeteoClient internal constructor(
    baseClient: OkHttpClient,
    private val forecastBaseUrl: HttpUrl,
    private val geocodingBaseUrl: HttpUrl,
    allowedHosts: Set<String>,
    private val maxResponseBytes: Long,
    private val clockMs: () -> Long,
) {
    constructor(
        okHttpClient: OkHttpClient = defaultOkHttpClient(),
        clockMs: () -> Long = System::currentTimeMillis,
    ) : this(
        baseClient = okHttpClient,
        forecastBaseUrl = DEFAULT_FORECAST_URL,
        geocodingBaseUrl = DEFAULT_GEOCODING_URL,
        allowedHosts = DEFAULT_ALLOWED_HOSTS,
        maxResponseBytes = DEFAULT_MAX_RESPONSE_BYTES,
        clockMs = clockMs,
    )

    private val normalizedAllowedHosts: Set<String> =
        allowedHosts.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    private val hostEnforcingInterceptor = Interceptor { chain ->
        val req = chain.request()
        validateRequest(req)
        chain.proceed(req)
    }

    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(hostEnforcingInterceptor)
        .build()

    /**
     * Fetches current temperature, apparent temperature, precipitation probability,
     * and relative humidity for the given coarse [location].
     */
    suspend fun fetchForecast(location: WeatherLocation): WeatherContext {
        val url = forecastBaseUrl.newBuilder()
            .addPathSegments("v1/forecast")
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", location.latitude))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", location.longitude))
            .addQueryParameter(
                "current",
                "temperature_2m,apparent_temperature,precipitation_probability,relative_humidity_2m",
            )
            .addQueryParameter("timezone", "auto")
            .build()

        val payload = executeBoundedGet(url)
        return parseAndValidateForecast(payload, fetchedAtEpochMs = clockMs())
    }

    /**
     * Fetches a 7-day daily forecast for [latitude] / [longitude], reusing the strict
     * HTTPS host allowlist, no-redirect, and `<= 256 KB` bounded GET guard.
     */
    suspend fun fetchWeeklyForecast(
        latitude: Double,
        longitude: Double,
    ): Result<List<DailyWeatherForecast>> = try {
        if (!latitude.isFinite() || latitude !in -90.0..90.0) {
            throw WeatherValidationException("Latitude out of range [-90, 90]: $latitude")
        }
        if (!longitude.isFinite() || longitude !in -180.0..180.0) {
            throw WeatherValidationException("Longitude out of range [-180, 180]: $longitude")
        }
        val url = forecastBaseUrl.newBuilder()
            .addPathSegments("v1/forecast")
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", latitude))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", longitude))
            .addQueryParameter(
                "daily",
                "temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code",
            )
            .addQueryParameter("forecast_days", WEEKLY_FORECAST_DAYS.toString())
            .addQueryParameter("timezone", "auto")
            .build()

        val payload = executeBoundedGet(url)
        Result.success(parseAndValidateWeeklyForecast(payload, fetchedEpochMs = clockMs()))
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    /**
     * Convenience overload fetching a 7-day forecast for [location].
     */
    suspend fun fetchWeeklyForecast(location: WeatherLocation): Result<List<DailyWeatherForecast>> =
        fetchWeeklyForecast(location.latitude, location.longitude)

    /**
     * Searches coarse cities by name using Open-Meteo's geocoding API (no device GPS).
     */
    suspend fun searchCities(query: String, limit: Int = 5): List<WeatherLocation> {
        val sanitized = query.filterNot { it.isISOControl() }.trim()
        if (sanitized.length < MIN_CITY_QUERY_LENGTH) {
            return emptyList()
        }
        val cappedQuery = sanitized.take(MAX_CITY_QUERY_LENGTH)
        val safeCount = limit.coerceIn(1, MAX_CITY_RESULTS)

        val url = geocodingBaseUrl.newBuilder()
            .addPathSegments("v1/search")
            .addQueryParameter("name", cappedQuery)
            .addQueryParameter("count", safeCount.toString())
            .addQueryParameter("language", "en")
            .addQueryParameter("format", "json")
            .build()

        val payload = executeBoundedGet(url)
        return parseAndValidateGeocoding(payload)
    }

    internal suspend fun executeBoundedGet(url: HttpUrl): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        validateRequest(request)

        return withContext(Dispatchers.IO) {
            val call = client.newCall(request)
            val cancellationHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    call.cancel()
                }
            }
            try {
                val response = try {
                    call.execute()
                } catch (io: IOException) {
                    throw WeatherNetworkException("Open-Meteo request failed: ${io.message}", io)
                }
                response.use { resp ->
                    if (resp.isRedirect) {
                        throw WeatherSecurityException("Redirects are forbidden for Open-Meteo requests (HTTP ${resp.code})")
                    }
                    if (!resp.isSuccessful) {
                        throw WeatherNetworkException("Open-Meteo returned HTTP ${resp.code}")
                    }
                    val body = resp.body
                        ?: throw WeatherValidationException("Open-Meteo returned empty response body")
                    readBoundedUtf8(body, maxResponseBytes)
                }
            } finally {
                cancellationHandle?.dispose()
            }
        }
    }

    private fun validateRequest(request: Request) {
        if (!request.method.equals("GET", ignoreCase = true)) {
            throw WeatherSecurityException("Only HTTP GET is permitted, got ${request.method}")
        }
        val url = request.url
        if (!url.isHttps) {
            throw WeatherSecurityException("HTTPS is strictly required for Open-Meteo requests")
        }
        val host = url.host.lowercase(Locale.ROOT)
        if (host !in normalizedAllowedHosts) {
            throw WeatherSecurityException("Untrusted Open-Meteo host rejected: $host")
        }
    }

    private fun readBoundedUtf8(body: ResponseBody, maxBytes: Long): String {
        val declaredLen = body.contentLength()
        if (declaredLen > maxBytes) {
            throw WeatherSecurityException(
                "Open-Meteo declared Content-Length $declaredLen exceeds cap $maxBytes bytes",
            )
        }
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw WeatherSecurityException(
                        "Open-Meteo response body exceeded cap of $maxBytes bytes",
                    )
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    internal fun parseAndValidateForecast(payload: String, fetchedAtEpochMs: Long): WeatherContext {
        val dto = try {
            json.decodeFromString(ForecastResponseDto.serializer(), payload)
        } catch (e: SerializationException) {
            throw WeatherValidationException("Malformed Open-Meteo forecast JSON", e)
        } catch (e: IllegalArgumentException) {
            throw WeatherValidationException("Invalid Open-Meteo forecast JSON", e)
        }

        val current = dto.current
            ?: throw WeatherValidationException("Missing 'current' weather object in Open-Meteo response")
        val tempC = current.temperature2m
            ?: throw WeatherValidationException("Missing 'temperature_2m' in Open-Meteo response")
        val apparentTempC = current.apparentTemperature
            ?: throw WeatherValidationException("Missing 'apparent_temperature' in Open-Meteo response")
        val precipProb = current.precipitationProbability
            ?: throw WeatherValidationException("Missing 'precipitation_probability' in Open-Meteo response")
        val humidity = current.relativeHumidity2m
            ?: throw WeatherValidationException("Missing 'relative_humidity_2m' in Open-Meteo response")

        if (!tempC.isFinite() || tempC !in TEMP_C_RANGE) {
            throw WeatherValidationException("temperature_2m out of valid range $TEMP_C_RANGE: $tempC")
        }
        if (!apparentTempC.isFinite() || apparentTempC !in APPARENT_TEMP_C_RANGE) {
            throw WeatherValidationException(
                "apparent_temperature out of valid range $APPARENT_TEMP_C_RANGE: $apparentTempC",
            )
        }
        if (!precipProb.isFinite() || precipProb !in PERCENT_RANGE) {
            throw WeatherValidationException(
                "precipitation_probability out of valid range $PERCENT_RANGE: $precipProb",
            )
        }
        if (!humidity.isFinite() || humidity !in PERCENT_RANGE) {
            throw WeatherValidationException(
                "relative_humidity_2m out of valid range $PERCENT_RANGE: $humidity",
            )
        }

        return WeatherContext(
            tempC = tempC,
            apparentTempC = apparentTempC,
            precipProb = precipProb,
            humidity = humidity,
            fetchedAtEpochMs = fetchedAtEpochMs,
        )
    }

    internal fun parseAndValidateWeeklyForecast(
        payload: String,
        fetchedEpochMs: Long,
    ): List<DailyWeatherForecast> {
        val dto = try {
            json.decodeFromString(WeeklyForecastResponseDto.serializer(), payload)
        } catch (e: SerializationException) {
            throw WeatherValidationException("Malformed Open-Meteo weekly forecast JSON", e)
        } catch (e: IllegalArgumentException) {
            throw WeatherValidationException("Invalid Open-Meteo weekly forecast JSON", e)
        }

        val daily = dto.daily
            ?: throw WeatherValidationException("Missing 'daily' weather object in Open-Meteo response")
        val dates = daily.time
            ?: throw WeatherValidationException("Missing 'daily.time' in Open-Meteo response")
        val tempMaxList = daily.temperature2mMax
            ?: throw WeatherValidationException("Missing 'daily.temperature_2m_max' in Open-Meteo response")
        val tempMinList = daily.temperature2mMin
            ?: throw WeatherValidationException("Missing 'daily.temperature_2m_min' in Open-Meteo response")
        val precipList = daily.precipitationProbabilityMax
            ?: throw WeatherValidationException("Missing 'daily.precipitation_probability_max' in Open-Meteo response")
        val weatherCodes = daily.weatherCode

        if (dates.isEmpty() || dates.size > WEEKLY_FORECAST_DAYS) {
            throw WeatherValidationException("Expected 1..$WEEKLY_FORECAST_DAYS daily entries, got ${dates.size}")
        }
        if (tempMaxList.size != dates.size || tempMinList.size != dates.size || precipList.size != dates.size) {
            throw WeatherValidationException("Mismatched daily forecast array lengths")
        }
        if (weatherCodes != null && weatherCodes.size != dates.size) {
            throw WeatherValidationException("Mismatched daily.weather_code array length")
        }

        val seenDates = HashSet<String>(dates.size)
        val results = ArrayList<DailyWeatherForecast>(dates.size)
        for (i in dates.indices) {
            val dateIso = dates[i]?.trim()
                ?: throw WeatherValidationException("Null date at daily.time[$i]")
            if (!ISO_DATE_REGEX.matches(dateIso) || !seenDates.add(dateIso)) {
                throw WeatherValidationException("Invalid or duplicate date in daily.time[$i]: $dateIso")
            }

            val maxC = tempMaxList[i]
                ?: throw WeatherValidationException("Null temperature_2m_max at index $i")
            val minC = tempMinList[i]
                ?: throw WeatherValidationException("Null temperature_2m_min at index $i")
            val precipRaw = precipList[i]
                ?: throw WeatherValidationException("Null precipitation_probability_max at index $i")

            if (!minC.isFinite() || minC !in TEMP_C_RANGE) {
                throw WeatherValidationException("daily temp_min out of valid range $TEMP_C_RANGE: $minC")
            }
            if (!maxC.isFinite() || maxC !in TEMP_C_RANGE) {
                throw WeatherValidationException("daily temp_max out of valid range $TEMP_C_RANGE: $maxC")
            }
            if (maxC < minC) {
                throw WeatherValidationException("daily temp_max ($maxC) < temp_min ($minC)")
            }
            if (!precipRaw.isFinite() || precipRaw !in PERCENT_RANGE) {
                throw WeatherValidationException("daily precip out of valid range $PERCENT_RANGE: $precipRaw")
            }
            val precipPct = precipRaw.roundToInt().coerceIn(0, 100)

            val code = if (weatherCodes != null) {
                weatherCodes[i] ?: throw WeatherValidationException("Null weather_code at index $i")
            } else {
                0
            }
            if (code !in 0..99) {
                throw WeatherValidationException("daily weather_code out of WMO range [0, 99]: $code")
            }

            results.add(
                DailyWeatherForecast(
                    dateIso = dateIso,
                    tempMinC = minC,
                    tempMaxC = maxC,
                    precipProbPct = precipPct,
                    weatherCode = code,
                    conditionSummary = summarizeWmoWeatherCode(code, precipPct),
                    fetchedEpochMs = fetchedEpochMs,
                ),
            )
        }
        return results
    }

    internal fun parseAndValidateGeocoding(payload: String): List<WeatherLocation> {
        val dto = try {
            json.decodeFromString(GeocodingResponseDto.serializer(), payload)
        } catch (e: SerializationException) {
            throw WeatherValidationException("Malformed Open-Meteo geocoding JSON", e)
        } catch (e: IllegalArgumentException) {
            throw WeatherValidationException("Invalid Open-Meteo geocoding JSON", e)
        }

        return dto.results.orEmpty().mapNotNull { item ->
            val rawName = item.name?.filterNot { it.isISOControl() }?.trim().orEmpty()
            val lat = item.latitude
            val lon = item.longitude
            if (rawName.isBlank() || lat == null || lon == null) {
                return@mapNotNull null
            }
            if (!lat.isFinite() || lat !in -90.0..90.0 || !lon.isFinite() || lon !in -180.0..180.0) {
                return@mapNotNull null
            }
            WeatherLocation(
                name = rawName.take(MAX_CITY_QUERY_LENGTH),
                latitude = lat,
                longitude = lon,
                country = item.country?.filterNot { it.isISOControl() }?.trim().orEmpty().take(MAX_CITY_QUERY_LENGTH),
                admin1 = item.admin1?.filterNot { it.isISOControl() }?.trim().orEmpty().take(MAX_CITY_QUERY_LENGTH),
            )
        }
    }

    @Serializable
    private data class ForecastResponseDto(
        val current: CurrentWeatherDto? = null,
    )

    @Serializable
    private data class CurrentWeatherDto(
        @SerialName("temperature_2m") val temperature2m: Double? = null,
        @SerialName("apparent_temperature") val apparentTemperature: Double? = null,
        @SerialName("precipitation_probability") val precipitationProbability: Double? = null,
        @SerialName("relative_humidity_2m") val relativeHumidity2m: Double? = null,
    )

    @Serializable
    private data class WeeklyForecastResponseDto(
        val daily: DailyWeatherDto? = null,
    )

    @Serializable
    private data class DailyWeatherDto(
        val time: List<String?>? = null,
        @SerialName("temperature_2m_max") val temperature2mMax: List<Double?>? = null,
        @SerialName("temperature_2m_min") val temperature2mMin: List<Double?>? = null,
        @SerialName("precipitation_probability_max") val precipitationProbabilityMax: List<Double?>? = null,
        @SerialName("weather_code") val weatherCode: List<Int?>? = null,
    )

    @Serializable
    private data class GeocodingResponseDto(
        val results: List<GeocodingResultDto>? = null,
    )

    @Serializable
    private data class GeocodingResultDto(
        val name: String? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val country: String? = null,
        val admin1: String? = null,
    )

    companion object {
        const val HOST_FORECAST = "api.open-meteo.com"
        const val HOST_GEOCODING = "geocoding-api.open-meteo.com"
        const val DEFAULT_MAX_RESPONSE_BYTES = 256L * 1024L
        const val MIN_CITY_QUERY_LENGTH = 2
        const val MAX_CITY_QUERY_LENGTH = 80
        const val MAX_CITY_RESULTS = 10
        const val WEEKLY_FORECAST_DAYS = 7

        val DEFAULT_ALLOWED_HOSTS: Set<String> = setOf(HOST_FORECAST, HOST_GEOCODING)
        val DEFAULT_FORECAST_URL: HttpUrl = "https://$HOST_FORECAST".toHttpUrl()
        val DEFAULT_GEOCODING_URL: HttpUrl = "https://$HOST_GEOCODING".toHttpUrl()

        val TEMP_C_RANGE = -50.0..60.0
        val APPARENT_TEMP_C_RANGE = -60.0..65.0
        val PERCENT_RANGE = 0.0..100.0
        private val ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

        internal fun summarizeWmoWeatherCode(code: Int, precipProbPct: Int): String = when (code) {
            0 -> "Clear sky"
            1, 2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Foggy"
            in 51..57 -> "Drizzle"
            in 61..67 -> "Rain"
            in 71..77 -> "Snow"
            in 80..82 -> "Rain showers"
            in 85..86 -> "Snow showers"
            in 95..99 -> "Thunderstorm"
            else -> if (precipProbPct >= 50) "Rain likely" else "Variable"
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
