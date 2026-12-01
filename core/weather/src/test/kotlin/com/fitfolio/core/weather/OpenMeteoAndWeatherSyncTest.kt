package com.fitfolio.core.weather

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenMeteoAndWeatherSyncTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var tls: TestTlsSupport.TlsBundle
    private lateinit var locationStore: SharedPreferencesWeatherLocationStore
    private lateinit var wardrobeRepo: FakeWeatherWardrobeRepository
    private var nowMs: Long = 1_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SharedPreferencesWeatherLocationStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        locationStore = SharedPreferencesWeatherLocationStore(context)
        wardrobeRepo = FakeWeatherWardrobeRepository()

        tls = TestTlsSupport.createLocalhostTls()
        server = MockWebServer()
        server.useHttps(tls.serverSocketFactory, false)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun clientAgainstServer(
        allowedHosts: Set<String> = setOf("localhost", "127.0.0.1"),
        maxBytes: Long = OpenMeteoClient.DEFAULT_MAX_RESPONSE_BYTES,
    ): OpenMeteoClient {
        val baseUrl = server.url("/").newBuilder().host("localhost").build()
        return OpenMeteoClient(
            baseClient = tls.clientOkHttp,
            forecastBaseUrl = baseUrl,
            geocodingBaseUrl = baseUrl,
            allowedHosts = allowedHosts,
            maxResponseBytes = maxBytes,
            clockMs = { nowMs },
        )
    }

    @Test
    fun `enforcesHttpsAndStrictHostAllowlist`() = runBlocking {
        val cleartextClient = OpenMeteoClient(
            baseClient = tls.clientOkHttp,
            forecastBaseUrl = "http://api.open-meteo.com".toHttpUrl(),
            geocodingBaseUrl = "https://geocoding-api.open-meteo.com".toHttpUrl(),
            allowedHosts = OpenMeteoClient.DEFAULT_ALLOWED_HOSTS,
            maxResponseBytes = OpenMeteoClient.DEFAULT_MAX_RESPONSE_BYTES,
            clockMs = { nowMs },
        )
        try {
            cleartextClient.fetchForecast(WeatherLocation.DEFAULT)
            fail("Expected WeatherSecurityException for cleartext HTTP")
        } catch (_: WeatherSecurityException) {
            // expected
        }

        val evilHostClient = OpenMeteoClient(
            baseClient = tls.clientOkHttp,
            forecastBaseUrl = "https://evil.example.com".toHttpUrl(),
            geocodingBaseUrl = "https://geocoding-api.open-meteo.com".toHttpUrl(),
            allowedHosts = OpenMeteoClient.DEFAULT_ALLOWED_HOSTS,
            maxResponseBytes = OpenMeteoClient.DEFAULT_MAX_RESPONSE_BYTES,
            clockMs = { nowMs },
        )
        try {
            evilHostClient.fetchForecast(WeatherLocation.DEFAULT)
            fail("Expected WeatherSecurityException for untrusted host")
        } catch (_: WeatherSecurityException) {
            // expected
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `rejectsOversizedResponsesAndRedirects`() = runBlocking {
        // 1. Oversized body (> 256 bytes tight cap)
        val tightClient = clientAgainstServer(maxBytes = 256L)
        val hugePadding = "x".repeat(512)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"current":{"temperature_2m":20.0,"apparent_temperature":20.0,"precipitation_probability":10,"relative_humidity_2m":50},"pad":"$hugePadding"}"""),
        )
        try {
            tightClient.fetchForecast(WeatherLocation.DEFAULT)
            fail("Expected WeatherSecurityException on oversized body")
        } catch (_: WeatherSecurityException) {
            // expected
        }

        // 2. HTTP redirect blocked
        val normalClient = clientAgainstServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "http://evil.example.com/steal"),
        )
        try {
            normalClient.fetchForecast(WeatherLocation.DEFAULT)
            fail("Expected WeatherSecurityException on HTTP redirect")
        } catch (_: WeatherSecurityException) {
            // expected
        }
    }

    @Test
    fun `rejectsInvalidSchemaAndOutOfBoundsWeather`() = runBlocking {
        val client = clientAgainstServer()
        val badPayloads = listOf(
            """{"current":{"temperature_2m":99.0,"apparent_temperature":20.0,"precipitation_probability":10,"relative_humidity_2m":50}}""",
            """{"current":{"temperature_2m":20.0,"apparent_temperature":-75.0,"precipitation_probability":10,"relative_humidity_2m":50}}""",
            """{"current":{"temperature_2m":20.0,"apparent_temperature":20.0,"precipitation_probability":105,"relative_humidity_2m":50}}""",
            """{"current":{"temperature_2m":20.0,"apparent_temperature":20.0,"precipitation_probability":10,"relative_humidity_2m":-1}}""",
            """{"current":{"temperature_2m":20.0,"apparent_temperature":20.0,"precipitation_probability":10}}""",
            """not valid json""",
        )

        for (payload in badPayloads) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(payload))
            try {
                client.fetchForecast(WeatherLocation.DEFAULT)
                fail("Expected WeatherValidationException for payload: $payload")
            } catch (_: WeatherValidationException) {
                // expected
            }
        }
    }

    @Test
    fun `sixHourCacheHitStaleRefreshAndOfflineFallback`() = runBlocking {
        val client = clientAgainstServer()
        val service = WeatherSyncService(
            wardrobeRepository = wardrobeRepo,
            openMeteoClient = client,
            locationStore = locationStore,
            ttlMs = WeatherSyncService.DEFAULT_CACHE_TTL_MS,
            clockMs = { nowMs },
        )

        // 1. Offline with empty cache falls back cleanly to default WeatherContext without throwing
        server.enqueue(MockResponse().setResponseCode(503))
        val emptyOffline = service.syncIfStale()
        assertEquals(WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK, emptyOffline.source)
        assertTrue(emptyOffline.isStale)
        assertNotNull(emptyOffline.errorMessage)
        assertEquals(21.0, emptyOffline.weather.tempC, 1e-6)
        assertNull(wardrobeRepo.getWeather())

        // 2. Initial fetch succeeds and saves to Room weather_cache
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"current":{"temperature_2m":26.4,"apparent_temperature":27.1,"precipitation_probability":15,"relative_humidity_2m":52}}""",
            ),
        )
        val firstSync = service.syncIfStale()
        assertEquals(WeatherSyncSource.NETWORK_REFRESHED, firstSync.source)
        assertFalse(firstSync.isStale)
        assertEquals(26.4, firstSync.weather.tempC, 1e-6)
        assertEquals(nowMs, firstSync.weather.fetchedAtEpochMs)
        assertEquals(firstSync.weather, wardrobeRepo.getWeather())
        assertEquals(2, server.requestCount)

        // 3. Within 6h TTL (e.g. +5h 59m): cache hit, zero network calls
        nowMs += WeatherSyncService.DEFAULT_CACHE_TTL_MS - 60_000L
        val cacheHit = service.syncIfStale()
        assertEquals(WeatherSyncSource.CACHE_FRESH, cacheHit.source)
        assertFalse(cacheHit.isStale)
        assertEquals(26.4, cacheHit.weather.tempC, 1e-6)
        assertEquals(2, server.requestCount)

        // 4. Past 6h TTL (+2m): stale -> triggers Open-Meteo fetch and verifies query parameters
        nowMs += 120_000L
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"current":{"temperature_2m":17.5,"apparent_temperature":16.2,"precipitation_probability":80,"relative_humidity_2m":88}}""",
            ),
        )
        val staleRefresh = service.syncIfStale()
        assertEquals(WeatherSyncSource.NETWORK_REFRESHED, staleRefresh.source)
        assertEquals(17.5, staleRefresh.weather.tempC, 1e-6)
        assertEquals(80.0, staleRefresh.weather.precipProb, 1e-6)
        val recordedReq = server.takeRequest() // req 1
        server.takeRequest() // req 2
        val req3 = server.takeRequest()
        assertEquals("/v1/forecast", req3.requestUrl?.encodedPath)
        assertEquals(
            "temperature_2m,apparent_temperature,precipitation_probability,relative_humidity_2m",
            req3.requestUrl?.queryParameter("current"),
        )
        assertNotNull(recordedReq)

        // 5. Force refresh while offline falls back cleanly to previously cached weather
        nowMs += 10_000L
        server.enqueue(MockResponse().setResponseCode(500))
        val offlineCached = service.syncIfStale(forceRefresh = true)
        assertEquals(WeatherSyncSource.OFFLINE_CACHE_FALLBACK, offlineCached.source)
        assertTrue(offlineCached.isStale)
        assertEquals(17.5, offlineCached.weather.tempC, 1e-6)
    }

    @Test
    fun `citySearchAndSharedPrefsPersistence`() = runBlocking {
        val client = clientAgainstServer()
        val service = WeatherSyncService(
            wardrobeRepository = wardrobeRepo,
            openMeteoClient = client,
            locationStore = locationStore,
            ttlMs = WeatherSyncService.DEFAULT_CACHE_TTL_MS,
            clockMs = { nowMs },
        )

        // Blank/short queries return empty without network call
        val shortResult = service.searchCities("a")
        assertTrue(shortResult.isSuccess)
        assertTrue(shortResult.getOrThrow().isEmpty())
        assertEquals(0, server.requestCount)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"results":[{"name":"Mumbai","latitude":19.076,"longitude":72.8777,"country":"India","admin1":"Maharashtra"},{"name":"Invalid","latitude":200.0,"longitude":10.0}]}""",
            ),
        )
        val searchResult = service.searchCities("Mumbai")
        assertTrue(searchResult.isSuccess)
        val cities = searchResult.getOrThrow()
        assertEquals(1, cities.size)
        assertEquals("Mumbai", cities[0].name)
        assertEquals("Mumbai, Maharashtra, India", cities[0].displayLabel)

        // Selecting location persists in SharedPreferences and forces refresh
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"current":{"temperature_2m":31.0,"apparent_temperature":34.5,"precipitation_probability":20,"relative_humidity_2m":72}}""",
            ),
        )
        val updated = service.selectLocationAndRefresh(cities[0])
        assertEquals(WeatherSyncSource.NETWORK_REFRESHED, updated.source)
        assertEquals(31.0, updated.weather.tempC, 1e-6)
        assertEquals("Mumbai", locationStore.selectedLocation.value.name)

        // Re-instantiating store reads persisted city from MODE_PRIVATE SharedPreferences
        val reloadedStore = SharedPreferencesWeatherLocationStore(context)
        assertEquals("Mumbai", reloadedStore.getSelectedLocation().name)
        assertEquals(19.076, reloadedStore.getSelectedLocation().latitude, 1e-4)
    }

    private class FakeWeatherWardrobeRepository : WardrobeRepository {
        private val weatherFlow = MutableStateFlow<WeatherContext?>(null)
        override fun observeWeather(): Flow<WeatherContext?> = weatherFlow
        override suspend fun getWeather(): WeatherContext? = weatherFlow.value
        override suspend fun saveWeather(weather: WeatherContext) {
            weatherFlow.value = weather
        }

        override fun observeGarments(): Flow<List<Garment>> = emptyFlow()
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = emptyFlow()
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = emptyList()
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = emptyList()
        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = null
        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {}
        override suspend fun deleteGarment(id: String) {}
        override suspend fun updateStockCount(id: String, stockCount: Int) {}
        override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? = null
        override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = emptyList()
        override suspend fun saveEmbedding(embedding: GarmentEmbedding) {}
        override suspend fun markDidLaundry() {}
        override suspend fun markCleanNow(garmentId: String) {}
        override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}
        override fun observePairEdges(): Flow<List<PairEdge>> = emptyFlow()
        override suspend fun getAllPairEdges(): List<PairEdge> = emptyList()
        override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? = null
        override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = emptyFlow()
        override fun observeTotalWoreCount(): Flow<Int> = emptyFlow()
        override suspend fun getTotalWoreCount(): Int = 0
        override suspend fun recordWoreThis(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override suspend fun recordSwapOnePiece(topId: String, bottomId: String, footwearId: String, layerId: String?, swappedSlot: GarmentSlot, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, keptPairBonus: Double, nowEpochMs: Long) {}
        override suspend fun recordNeverPair(itemId1: String, itemId2: String, topId: String?, bottomId: String?, footwearId: String?, layerId: String?, lane: OccasionLane?, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override fun observeColorProfiles(): Flow<List<UserColorProfile>> = emptyFlow()
        override suspend fun getColorProfiles(): List<UserColorProfile> = emptyList()
        override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {}
        override fun observeTripPacks(): Flow<List<TripPack>> = emptyFlow()
        override suspend fun getTripPack(id: String): TripPack? = null
        override suspend fun saveTripPack(tripPack: TripPack) {}
        override suspend fun deleteTripPack(id: String) {}
    }
}
