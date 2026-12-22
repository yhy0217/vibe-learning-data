package com.faire.shipments.shipping_rate

import com.faire.core.http.toJson
import com.faire.core.inject.ActionScoper
import com.faire.core.time.Clock
import com.faire.interceptors.BrandOrderTokenScope
import com.faire.settings.Settings
import com.faire.settings.ShipmentSetting
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import okhttp3.Interceptor
import okhttp3.Response
import java.time.Instant

/**
 * A network interceptor that records the request and response of API calls to get shipping rates
 * from shipping vendors. In order for such calls to be recorded, the calls should be wrapped around
 * an action scope with a boolean [com.google.inject.Key] annotated with [ForShippingRateDataCollection] with
 * a value of true.
 *
 * It is expected that this interceptor is added to the [OkHttpClient] for any API that we use to get shipping rates.
 */
@Singleton
class ShippingRateDataCollectionFromVendorsNetworkInterceptor @Inject internal constructor(
    private val brandOrderTokenScope: BrandOrderTokenScope,
    private val actionScoper: ActionScoper,
    @ForShippingRateDataCollection private val actionScopedNominalShippingRate: ActionScoped<Boolean>,
    private val shippingRateKinesisRecorder: ShippingRateKinesisRecorder,
    private val settings: Settings,
    private val gson: Gson,
    private val clock: Clock,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (actionScoper.inScope()
            && actionScopedNominalShippingRate.get()
            && settings.get(ShipmentSetting.ENABLE_SHIPPING_RATES_DATA_COLLECTION)
        ) {
            shippingRateKinesisRecorder.addRecord(
                ShippingRateKinesisRecorder.ShippingRateRecord(
                    requestMethod = request.method,
                    requestUrl = request.url.toString(),
                    requestJson = request.body?.toJson(gson),
                    responseJson = response.peekBody(Long.MAX_VALUE).string(),
                    responseCode = response.code,
                    brandOrderToken = brandOrderTokenScope.getBrandOrderTokenOrNull()?.id,
                    createdAt = Instant.ofEpochMilli(clock.currentTimeMillis()),
                ),
            )
        }

        return response
    }
}
