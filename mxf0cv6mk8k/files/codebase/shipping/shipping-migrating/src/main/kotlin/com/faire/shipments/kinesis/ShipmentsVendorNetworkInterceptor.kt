package com.faire.shipments.kinesis

import com.faire.core.http.toJson
import com.faire.core.inject.ActionScoper
import com.faire.core.time.Clock
import com.faire.interceptors.BrandOrderTokenScope
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord
import com.faire.shipments.metrics.CarrierVendorRequestMetric
import com.faire.shipments.shipping_rate.ForShippingRateDataCollection
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.time.Instant

@Singleton
class ShipmentsVendorNetworkInterceptor @Inject internal constructor(
    private val shipmentsVendorLogKinesisRecorder: ShipmentsVendorLogKinesisRecorder,
    private val brandOrderTokenScope: BrandOrderTokenScope,
    private val actionScoper: ActionScoper,
    @ForShippingRateDataCollection private val actionScopedNominalShippingRate: ActionScoped<Boolean>,
    private val clock: Clock,
    private val gson: Gson,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        CarrierVendorRequestMetric.record(
            host = request.url.host,
            httpStatusCode = response.code,
        )

        if (actionScoper.inScope() && actionScopedNominalShippingRate.get()) {
            return response
        }

        val requestJson = request.body?.toJson(gson)
        val responseJson = response.peekBody(Long.MAX_VALUE).string()
        val requestUrl = request.url
        val requestBaseUrl = HttpUrl.Builder()
            .scheme(requestUrl.scheme)
            .host(requestUrl.host)
            .build()
            .toString()
        shipmentsVendorLogKinesisRecorder.addRecord(
            ShipmentVendorLogRecord(
                requestMethod = request.method,
                requestBaseUrl = requestBaseUrl,
                requestUrl = requestUrl.toString(),
                requestJson = requestJson,
                responseJson = responseJson,
                responseCode = response.code,
                brandOrderToken = brandOrderTokenScope.getBrandOrderTokenOrNull()?.toString(),
                createdAt = Instant.ofEpochMilli(clock.currentTimeMillis()),
            ),
        )

        return response
    }
}
