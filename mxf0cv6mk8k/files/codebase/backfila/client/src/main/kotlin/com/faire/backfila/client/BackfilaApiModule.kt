package com.faire.backfila.client

import app.cash.backfila.client.BackfilaApi
import app.cash.backfila.client.OnStartup
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.wire.WireConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit

private const val DEFAULT_BACKFILA_BASE_URL = "http://backfila-web"

class BackfilaApiModule(
    private val baseUrl: String = DEFAULT_BACKFILA_BASE_URL,
) : KAbstractModule() {

    override fun configure() {
        bind(OnStartup::class.java).toInstance(OnStartup.CONTINUE_ON_STARTUP)
        optionalBinder<BackfillPauser>().setBinding().to<RealBackfillPauser>()
    }

    @Provides
    @Singleton
    internal fun provideBackfilaApi(okHttpClientBuilder: OkHttpClient.Builder): BackfilaApi {
        return newRetrofitBuilder(okHttpClientBuilder)
            .addConverterFactory(WireConverterFactory.create())
            .build()
            .create()
    }

    @Provides
    @Singleton
    internal fun provideBackfilaPauseApi(okHttpClientBuilder: OkHttpClient.Builder): BackfilaPauseApi {
        return newRetrofitBuilder(okHttpClientBuilder)
            .build()
            .create()
    }

    private fun newRetrofitBuilder(okHttpClientBuilder: OkHttpClient.Builder): Retrofit.Builder {
        val okHttpClient = okHttpClientBuilder
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .client(okHttpClient)
            .baseUrl(baseUrl)
    }
}
