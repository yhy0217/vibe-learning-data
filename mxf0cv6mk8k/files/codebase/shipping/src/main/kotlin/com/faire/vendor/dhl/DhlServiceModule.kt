package com.faire.vendor.dhl

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.addCredentials
import com.faire.core.http.removeAndAddHeader
import com.faire.core.misk.inject.KAbstractModule
import com.faire.metrics.MetricProxy
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.modules.ForShipments
import com.faire.vendor.dhl.api.DhlServiceAccount
import com.faire.vendor.dhl.api.DhlServiceApi
import com.google.gson.Gson
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.Credentials
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit

internal object DhlServiceModule : KAbstractModule() {

    @Provides
    @Singleton
    internal fun providesDhlServiceApis(
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        @ForDhl gson: Gson,
        metricProxyFactory: MetricProxy.Factory,
        @ForShipments okHttpClient: OkHttpClient,
    ): Map<DhlServiceAccount, DhlServiceApi> {
        val apiUrl = configVars.getString(BackendConfigKey.DHL_API_URL)

        return DhlServiceAccount.entries.associateWith { dhlServiceAccount ->
            val username = secretConfigVars.getSecretWithFallback(
                dhlServiceAccount.username,
                dhlServiceAccount.fallbackUsername,
            ).unsafelyDecode()
            val password = secretConfigVars.getSecretWithFallback(
                dhlServiceAccount.password,
                dhlServiceAccount.fallbackPassword,
            ).unsafelyDecode()

            createServiceApi(
                apiUrl = apiUrl,
                username = username,
                password = password,
                gson = gson,
                metricProxyFactory = metricProxyFactory,
                okHttpClient = okHttpClient,
            )
        }
    }

    private fun createServiceApi(
        apiUrl: String,
        username: String,
        password: String,
        gson: Gson,
        metricProxyFactory: MetricProxy.Factory,
        okHttpClient: OkHttpClient,
    ): DhlServiceApi {
        val creds = Credentials.basic(username, password)

        val dhlOkHttpClient = okHttpClient
            .newBuilder()
            .addCredentials("Authorization", creds)
            .addNetworkInterceptor { chain ->
                val originalRequest = chain.request()
                val newRequestBuilder = originalRequest.newBuilder()
                    .removeAndAddHeader("Content-Type", "application/json")
                chain.proceed(newRequestBuilder.build())
            }
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()

        val retrofit = Retrofit.Builder()
            .client(dhlOkHttpClient)
            .baseUrl(apiUrl)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()

        return metricProxyFactory.wrap(retrofit.create<DhlServiceApi>())
    }
}
