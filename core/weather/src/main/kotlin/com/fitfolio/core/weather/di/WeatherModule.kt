package com.fitfolio.core.weather.di

import com.fitfolio.core.weather.OpenMeteoClient
import com.fitfolio.core.weather.SharedPreferencesWeatherLocationStore
import com.fitfolio.core.weather.WeatherLocationStore
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncService
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class WeatherOkHttp

@Module
@InstallIn(SingletonComponent::class)
abstract class WeatherModule {

    @Binds
    @Singleton
    abstract fun bindWeatherLocationStore(
        impl: SharedPreferencesWeatherLocationStore,
    ): WeatherLocationStore

    @Binds
    @Singleton
    abstract fun bindWeatherRepository(
        impl: WeatherSyncService,
    ): WeatherRepository

    companion object {
        @Provides
        @Singleton
        @WeatherOkHttp
        fun provideWeatherOkHttpClient(): OkHttpClient = OpenMeteoClient.defaultOkHttpClient()

        @Provides
        @Singleton
        fun provideOpenMeteoClient(
            @WeatherOkHttp okHttpClient: OkHttpClient,
        ): OpenMeteoClient = OpenMeteoClient(okHttpClient = okHttpClient)
    }
}
