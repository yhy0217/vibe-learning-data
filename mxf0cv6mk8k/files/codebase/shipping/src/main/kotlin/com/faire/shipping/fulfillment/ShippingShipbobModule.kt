package com.faire.shipping.fulfillment

import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.FulfillmentSetting.SHIPBOB_SOCKET_LONG_TIMEOUT_MS
import com.faire.settings.FulfillmentSetting.SHIPBOB_SOCKET_TIMEOUT_MS
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.endpoint.shipbob.ShipbobOnboardingAction
import com.faire.shipping.fulfillment.endpoint.shipbob.ShipbobWebhookApi
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import com.faire.shipping.fulfillment.service.RealFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorClient
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorOauthClient
import com.faire.shipping.fulfillment.service.shipbob.WithShipbobLongTimeout
import com.faire.vendor.shipbob.CoreShipbobModule
import com.faire.vendor.shipbob.ForShipbob
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.google.gson.Gson
import com.google.inject.Provides
import jakarta.inject.Singleton
import misk.web.WebActionModule
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit

internal object ShippingShipbobModule : KAbstractModule() {
    override fun configure() {
        install(CoreShipbobModule)
        install(WebActionModule.create<ShipbobWebhookApi>())
        install(WebActionModule.create<ShipbobOnboardingAction>())
        bind<FulfillmentVendorClient>().to<ShipbobFulfillmentVendorClient>()
        bind<FulfillmentVendorOauthClient>().to<ShipbobFulfillmentVendorOauthClient>()
        bind<FulfillmentShipmentEventsService>().to<RealFulfillmentShipmentEventsService>()
    }

    @Provides
    @Singleton
    internal fun providesShipbobServiceApi(
        @ForShipbob baseUrl: String,
        okHttpClientBuilder: OkHttpClient.Builder,
        settings: Settings,
        @ForShipbob gson: Gson,
    ): ShipbobServiceApi {
        return createShipbobServiceApi(
            baseUrl = baseUrl,
            okHttpClientBuilder = okHttpClientBuilder,
            gson = gson,
            socketTimeoutMs = settings.get(SHIPBOB_SOCKET_TIMEOUT_MS),
        )
    }

    /** For ShipBob calls that can take longer than others to answer, such as createOrder. */
    @Provides
    @Singleton
    @WithShipbobLongTimeout
    internal fun providesShipbobServiceApiWithLongTimeout(
        @ForShipbob baseUrl: String,
        okHttpClientBuilder: OkHttpClient.Builder,
        settings: Settings,
        @ForShipbob gson: Gson,
    ): ShipbobServiceApi {
        return createShipbobServiceApi(
            baseUrl = baseUrl,
            okHttpClientBuilder = okHttpClientBuilder,
            gson = gson,
            socketTimeoutMs = settings.get(SHIPBOB_SOCKET_LONG_TIMEOUT_MS),
        )
    }

    private fun createShipbobServiceApi(
        baseUrl: String,
        okHttpClientBuilder: OkHttpClient.Builder,
        gson: Gson,
        socketTimeoutMs: Long,
    ): ShipbobServiceApi {
        val client = okHttpClientBuilder
            .readTimeout(socketTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(socketTimeoutMs, TimeUnit.MILLISECONDS)
            .build()

        val retrofit = Retrofit.Builder()
            .client(client)
            .baseUrl(baseUrl)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()

        return retrofit.create<ShipbobServiceApi>()
    }
}
