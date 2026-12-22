package com.faire.catalogs

import com.faire.catalogs.test.ForCatalogsTestRPCClients
import com.faire.core.env.Env
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import java.time.Duration

internal object TestCatalogsHttpClientBuilderModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForCatalogsTestRPCClients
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
