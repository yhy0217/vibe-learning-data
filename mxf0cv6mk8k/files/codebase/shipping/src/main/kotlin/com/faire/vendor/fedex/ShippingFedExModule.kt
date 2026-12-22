package com.faire.vendor.fedex

import com.faire.common.RedactedString
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.misk.inject.KAbstractModule
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipments.modules.ForShipments
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import com.faire.vendor.fedex.auth.FedExAuthenticator
import com.google.gson.Gson
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.create

internal object ShippingFedExModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun providesFedExServiceApis(
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        @ForShipments okHttpClient: OkHttpClient,
        fedExAuthenticatorFactory: FedExAuthenticator.Factory,
    ): Map<FedExServiceAccount, FedExServiceApi> {
        return FedExServiceAccount.entries.mapNotNull { fedExServiceAccount ->
            createServiceApi(
                fedExServiceAccount = fedExServiceAccount,
                configVars = configVars,
                secretConfigVars = secretConfigVars,
                gson = gson,
                okHttpClient = okHttpClient,
                fedExAuthenticatorFactory = fedExAuthenticatorFactory,
            )?.let { fedExServiceAccount to it }
        }.toMap()
    }

    private fun createServiceApi(
        fedExServiceAccount: FedExServiceAccount,
        configVars: ConfigVars,
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        okHttpClient: OkHttpClient,
        fedExAuthenticatorFactory: FedExAuthenticator.Factory,
    ): FedExServiceApi? {
        val apiUrl = configVars.getString(BackendConfigKey.FEDEX_API_URL)

        val clientId = getCredential(
            secretConfigVars = secretConfigVars,
            secretKey = fedExServiceAccount.clientId,
            fallbackKey = fedExServiceAccount.fallbackClientId,
            required = fedExServiceAccount.credentialsRequired,
        )
        val clientSecret = getCredential(
            secretConfigVars = secretConfigVars,
            secretKey = fedExServiceAccount.clientSecret,
            fallbackKey = fedExServiceAccount.fallbackClientSecret,
            required = fedExServiceAccount.credentialsRequired,
        )
        if (clientId == null || clientSecret == null) {
            return null
        }

        val fedexOkHttpClient = okHttpClient
            .newBuilder()
            .authenticator(
                fedExAuthenticatorFactory.create(
                    apiUrl = apiUrl,
                    clientId = clientId.unsafelyDecode(),
                    clientSecret = clientSecret.unsafelyDecode(),
                ),
            )
            .build()

        val retrofit = Retrofit.Builder()
            .client(fedexOkHttpClient)
            .baseUrl(apiUrl)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()

        return retrofit.create<FedExServiceApi>()
    }

    private fun getCredential(
        secretConfigVars: SecretConfigVars,
        secretKey: ShippingSecretConfigKey,
        fallbackKey: BackendConfigKey?,
        required: Boolean,
    ): RedactedString? {
        return when {
            fallbackKey != null -> secretConfigVars.getSecretWithFallback(secretKey, fallbackKey)
            required -> secretConfigVars.getSecretOrThrow(secretKey)
            else -> secretConfigVars.getSecret(secretKey)
        }
    }
}
