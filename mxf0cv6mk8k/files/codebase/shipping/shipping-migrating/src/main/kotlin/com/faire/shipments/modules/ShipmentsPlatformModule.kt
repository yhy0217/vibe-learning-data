package com.faire.shipments.modules

import com.faire.core.http.BlockPrivateAddresses
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.interceptors.OutboundAPILoggingInterceptor
import com.faire.okhttp.ExternalRequestMetricsInterceptor
import com.faire.shipments.kinesis.ShipmentsVendorNetworkInterceptor
import com.google.inject.Provides
import jakarta.inject.Qualifier
import okhttp3.OkHttpClient

private val REDACTED_FIELDS = setOf("name", "email", "phone", "street1", "zip", "UserCreatedFormFile")
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForShipments

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForShipmentsLabelDownload

object ShipmentsPlatformModule : KAbstractModule() {

    @Provides
    @ForShipments
    internal fun provideOkHttpClient(
        okHttpClient: OkHttpClient,
        shipmentsVendorNetworkInterceptor: ShipmentsVendorNetworkInterceptor,
        externalRequestMetricsInterceptor: ExternalRequestMetricsInterceptor,
        outboundAPILoggingInterceptor: OutboundAPILoggingInterceptor,
    ): OkHttpClient {
        return okHttpClient.newBuilder()
            .addInterceptor(shipmentsVendorNetworkInterceptor)
            .addInterceptor(externalRequestMetricsInterceptor)
            .addInterceptor(
                outboundAPILoggingInterceptor.apply {
                    setRedactedFields(REDACTED_FIELDS)
                    setLogger(Logger.getLogger(ProductArea.SHIPPING))
                },
            )
            .build()
    }

    @Provides
    @ForShipmentsLabelDownload
    internal fun provideLabelDownloadOkHttpClient(
        okHttpClient: OkHttpClient,
        externalRequestMetricsInterceptor: ExternalRequestMetricsInterceptor,
    ): OkHttpClient =
        BlockPrivateAddresses.protect(okHttpClient.newBuilder())
            .addInterceptor(externalRequestMetricsInterceptor)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
}
