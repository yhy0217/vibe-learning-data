package com.faire.vendor.easypost.modules

import com.faire.ChildUser
import com.faire.FaireEntity
import com.faire.UpsDapGhostCarrierChildUser
import com.faire.core.env.BackendConfigKey
import com.faire.core.http.addCredentials
import com.faire.core.misk.inject.KAbstractModule
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipments.modules.ForShipments
import com.faire.shipments.shipping_rate.ShippingRateDataCollectionFromVendorsNetworkInterceptor
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.UpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.api.WithHigherTimeout
import com.google.gson.FieldNamingPolicy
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

/**
 * See RealEasyPostShippingClientExternalServiceTest for testing using the real EasyPostModule
 */

private const val API_URL = "https://api.easypost.com/v2/"

object EasyPostModule : KAbstractModule() {

    @Singleton
    @Provides
    @FaireEntity
    internal fun providesEasyPostServiceForFaire(
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        @ForShipments okHttpClient: OkHttpClient,
        shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor,
    ): EasyPostServiceApi {
        val apiKey = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY,
            BackendConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY,
        ).unsafelyDecode()
        return createEasyPostService(
            gson = gson,
            creds = Credentials.basic(apiKey, ""),
            okHttpClient = okHttpClient,
            shippingRateDataCollectionFromVendorsNetworkInterceptor =
            shippingRateDataCollectionFromVendorsNetworkInterceptor,
            timeout = EasyPostTimeouts.CHILD_USER_TIMEOUT_SECONDS,
        )
    }

    /** EasyPost API can take long when buying labels for order with a high number (~10+) parcels
     *  specially for some carriers like FedEx. */
    @Singleton
    @Provides
    @WithHigherTimeout
    internal fun providesEasyPostServiceWithHigherTimeout(
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        @ForShipments okHttpClient: OkHttpClient,
        shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor,
    ): EasyPostServiceApi {
        val apiKey = secretConfigVars.getSecretWithFallback(
            ShippingSecretConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY,
            BackendConfigKey.EASY_POST_API_KEY_FAIRE_ENTITY,
        ).unsafelyDecode()
        return createEasyPostService(
            gson = gson,
            creds = Credentials.basic(apiKey, ""),
            okHttpClient = okHttpClient,
            shippingRateDataCollectionFromVendorsNetworkInterceptor =
            shippingRateDataCollectionFromVendorsNetworkInterceptor,
            timeout = EasyPostTimeouts.HIGHER_TIMEOUT_SECONDS,
        )
    }

    @Singleton
    @Provides
    @ChildUser
    internal fun providesEasyPostServiceForChildUser(
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        @ForShipments okHttpClient: OkHttpClient,
        shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor,
    ): EasyPostServiceApi {
        val apiKey = secretConfigVars.getSecretOrThrow(
            ShippingSecretConfigKey.EASY_POST_CHILD_API_KEY_FAIRE_ENTITY,
        ).unsafelyDecode()
        return createEasyPostService(
            gson = gson,
            creds = Credentials.basic(apiKey, ""),
            okHttpClient = okHttpClient,
            shippingRateDataCollectionFromVendorsNetworkInterceptor =
            shippingRateDataCollectionFromVendorsNetworkInterceptor,
            timeout = EasyPostTimeouts.CHILD_USER_TIMEOUT_SECONDS,
        )
    }

    @Singleton
    @Provides
    @UpsDapGhostCarrierChildUser
    internal fun providesUpsDapGhostAccountEasyPostServiceForChildUser(
        secretConfigVars: SecretConfigVars,
        gson: Gson,
        @ForShipments okHttpClient: OkHttpClient,
        shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor,
    ): UpsDapGhostAccountEasyPostServiceApi {
        val apiKey = secretConfigVars.getSecretOrThrow(
            ShippingSecretConfigKey.UPS_DAP_PRODUCTION_EASY_POST_CHILD_API_KEY_FAIRE_ENTITY,
        ).unsafelyDecode()
        return createEasyPostService(
            gson = gson,
            creds = Credentials.basic(apiKey, ""),
            okHttpClient = okHttpClient,
            shippingRateDataCollectionFromVendorsNetworkInterceptor =
            shippingRateDataCollectionFromVendorsNetworkInterceptor,
            timeout = EasyPostTimeouts.HIGHER_TIMEOUT_SECONDS,
        )
    }

    private inline fun <reified T> createEasyPostService(
        gson: Gson,
        creds: String,
        okHttpClient: OkHttpClient,
        shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor,
        timeout: Long,
    ): T {
        val easyPostOkHttpClient = okHttpClient
            .newBuilder()
            .addCredentials("Authorization", creds)
            .addInterceptor(shippingRateDataCollectionFromVendorsNetworkInterceptor)
            .addNetworkInterceptor { chain ->
                val originalRequest = chain.request()
                val newRequestBuilder = originalRequest.newBuilder()
                    .addHeader("Content-Type", "application/json")
                chain.proceed(newRequestBuilder.build())
            }
            .readTimeout(timeout, TimeUnit.SECONDS)
            .writeTimeout(timeout, TimeUnit.SECONDS)
            .callTimeout(timeout, TimeUnit.SECONDS)
            .build()

        val easyPostGson = gson.newBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
        val retrofit = Retrofit.Builder()
            .client(easyPostOkHttpClient)
            .baseUrl(API_URL)
            .addConverterFactory(GsonConverterFactory.create(easyPostGson))
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()

        return retrofit.create()
    }
}
