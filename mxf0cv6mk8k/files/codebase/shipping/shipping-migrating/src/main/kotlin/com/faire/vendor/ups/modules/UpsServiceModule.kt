package com.faire.vendor.ups.modules

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.removeAndAddHeader
import com.faire.core.misk.inject.KAbstractModule
import com.faire.metrics.MetricProxy
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.modules.ForShipments
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import com.faire.vendor.ups.auth.UpsAuthenticator
import com.google.gson.Gson
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.create

object UpsServiceModule : KAbstractModule() {

    @Provides
    @Singleton
    internal fun providesUpsServiceApis(
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        @ForUps gson: Gson,
        metricProxyFactory: MetricProxy.Factory,
        @ForShipments okHttpClient: OkHttpClient,
        upsAuthenticatorFactory: UpsAuthenticator.Factory,
    ): Map<UpsServiceAccount, UpsServiceApi> {
        return UpsServiceAccount.entries.associateWith { upsServiceAccount ->
            createOAuthServiceApi(
                upsServiceAccount = upsServiceAccount,
                configVars = configVars,
                secretConfigVars = secretConfigVars,
                gson = gson,
                metricProxyFactory = metricProxyFactory,
                okHttpClient = okHttpClient,
                upsAuthenticatorFactory = upsAuthenticatorFactory,
            )
        }
    }

    private fun createOAuthServiceApi(
        upsServiceAccount: UpsServiceAccount,
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        metricProxyFactory: MetricProxy.Factory,
        okHttpClient: OkHttpClient,
        upsAuthenticatorFactory: UpsAuthenticator.Factory,
    ): UpsServiceApi {
        val apiUrl = configVars.getString(BackendConfigKey.UPS_API_URL)
        val accountNumber = secretConfigVars.getSecretWithFallback(
            upsServiceAccount.accountNumber,
            upsServiceAccount.fallbackAccountNumber,
        ).unsafelyDecode()
        val clientId = secretConfigVars.getSecretWithFallback(
            upsServiceAccount.clientId,
            upsServiceAccount.fallbackClientId,
        ).unsafelyDecode()
        val clientSecret = secretConfigVars.getSecretWithFallback(
            upsServiceAccount.clientSecret,
            upsServiceAccount.fallbackClientSecret,
        ).unsafelyDecode()

        val upsOkHttpClient = okHttpClient
            .newBuilder()
            .authenticator(
                upsAuthenticatorFactory.create(
                    apiUrl = apiUrl,
                    clientId = clientId,
                    clientSecret = clientSecret,
                ),
            )
            .addNetworkInterceptor(UpsInterceptor(accountNumber))
            .build()

        val retrofit = Retrofit.Builder()
            .client(upsOkHttpClient)
            .baseUrl(apiUrl)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()

        return metricProxyFactory.wrap(retrofit.create<UpsServiceApi>())
    }

    private class UpsInterceptor(
        private val accountNumber: String,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val newRequest = chain.request().newBuilder()
                .removeAndAddHeader("ShipperNumber", accountNumber)
                .build()
            val response = chain.proceed(newRequest)
            return if (response.code == 503 && response.isDocumentUpload()) {
                // UPS sometimes returns 503 on unauthorized document uploads which OkHttp executes before authenticating
                // Returning 401 instead makes OkHttp to authenticate properly when that happens
                response.newBuilder().code(401).build()
            } else {
                response
            }
        }
    }
}

private fun Response.isDocumentUpload(): Boolean {
    return request.method == "POST" && request.url.toString().contains("api/paperlessdocuments/v1/upload")
}
