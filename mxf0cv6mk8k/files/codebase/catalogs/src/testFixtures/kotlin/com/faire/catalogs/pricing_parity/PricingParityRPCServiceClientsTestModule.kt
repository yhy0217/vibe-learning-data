package com.faire.catalogs.pricing_parity
import com.faire.catalogs.test.ForCatalogsTestRPCClients
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.pricing_parity.issue_cycle.BrandPricingIssueCycleRPCServiceClient
import com.faire.proto.pricing_parity.issue_cycle.GrpcBrandPricingIssueCycleRPCServiceClient
import com.faire.proto.pricing_parity.msrp_review.GrpcMsrpReviewRPCServiceClient
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewRPCServiceClient
import com.google.inject.Provider
import com.google.inject.Provides
import com.squareup.wire.GrpcCall
import com.squareup.wire.GrpcClient
import com.squareup.wire.GrpcClientStreamingCall
import com.squareup.wire.GrpcMethod
import com.squareup.wire.GrpcServerStreamingCall
import com.squareup.wire.GrpcStreamingCall
import jakarta.inject.Singleton
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient

/**
 * Provides gRPC clients for integration tests of the catalogs pricing parity gRPC services
 * (`MsrpReviewRPCService`, `BrandPricingIssueCycleRPCService`). Mirrors
 * `CatalogsRPCServiceClientTestModule`: the underlying [GrpcClient] is built lazily on the first
 * RPC call, after Jetty has finished starting, so `httpServerUrl` is guaranteed to be populated.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
object PricingParityRPCServiceClientsTestModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun buildMsrpReviewRPCServiceClient(
        @ForCatalogsTestRPCClients httpClientBuilder: OkHttpClient.Builder,
        jettyServiceProvider: Provider<JettyService>,
    ): MsrpReviewRPCServiceClient = GrpcMsrpReviewRPCServiceClient(
        lazyGrpcClient(httpClientBuilder, jettyServiceProvider),
    )

    @Singleton
    @Provides
    internal fun buildBrandPricingIssueCycleRPCServiceClient(
        @ForCatalogsTestRPCClients httpClientBuilder: OkHttpClient.Builder,
        jettyServiceProvider: Provider<JettyService>,
    ): BrandPricingIssueCycleRPCServiceClient = GrpcBrandPricingIssueCycleRPCServiceClient(
        lazyGrpcClient(httpClientBuilder, jettyServiceProvider),
    )

    private fun lazyGrpcClient(
        httpClientBuilder: OkHttpClient.Builder,
        jettyServiceProvider: Provider<JettyService>,
    ): GrpcClient {
        val underlyingGrpcClient: GrpcClient by lazy {
            val jettyService = jettyServiceProvider.get()
            jettyService.awaitRunning()
            GrpcClient.Builder()
                .client(httpClientBuilder.build())
                .baseUrl(jettyService.httpServerUrl)
                .build()
        }
        return object : GrpcClient() {
            override fun <S : Any, R : Any> newCall(
                method: GrpcMethod<S, R>,
            ): GrpcCall<S, R> = underlyingGrpcClient.newCall(method)

            override fun <S : Any, R : Any> newStreamingCall(
                method: GrpcMethod<S, R>,
            ): GrpcStreamingCall<S, R> = underlyingGrpcClient.newStreamingCall(method)

            override fun <S : Any, R : Any> newClientStreamingCall(
                method: GrpcMethod<S, R>,
            ): GrpcClientStreamingCall<S, R> = underlyingGrpcClient.newClientStreamingCall(method)

            override fun <S : Any, R : Any> newServerStreamingCall(
                method: GrpcMethod<S, R>,
            ): GrpcServerStreamingCall<S, R> = underlyingGrpcClient.newServerStreamingCall(method)
        }
    }
}
