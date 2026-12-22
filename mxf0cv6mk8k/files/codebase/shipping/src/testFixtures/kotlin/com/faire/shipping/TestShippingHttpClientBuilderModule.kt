package com.faire.shipping

import com.faire.core.env.Env
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import java.time.Duration

@Qualifier
annotation class ForShippingTestRPCClients

internal object TestShippingHttpClientBuilderModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForShippingTestRPCClients
    fun provideHttpClientBuilder(
        env: Env,
    ): OkHttpClient.Builder {
        check(env.isTest) { "Only available in tests!" }

        @Suppress("DoNotCallOkHttpClientBuilderDirectly") // blocked except in tests
        return OkHttpClient.Builder()
            // We need to be able to debug!
            .callTimeout(Duration.ofMinutes(10))
            .readTimeout(Duration.ofMinutes(10))
    }
}
