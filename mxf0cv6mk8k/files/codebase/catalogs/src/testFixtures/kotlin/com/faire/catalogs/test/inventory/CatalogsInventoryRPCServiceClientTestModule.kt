package com.faire.catalogs.test.inventory

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.GrpcCatalogsInventoryRPCServiceClient
import com.faire.catalogs.test.ForCatalogsTestRPCClients
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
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

@TagProductArea(ProductArea.INVENTORY)
object CatalogsInventoryRPCServiceClientTestModule : KAbstractModule() {
    /**
     * Provide [CatalogsInventoryRPCServiceClient] as a thin [GrpcClient] wrapper whose underlying
     * [GrpcClient] is materialised on the first gRPC call, not at Guice provider-resolution time.
     *
     * Mirrors the deferred pattern from `CatalogsRPCServiceClientTestModule` (#251666). With
     * per-class injector caching (the default) + MiskTest initialisation ordering, Guice could resolve the
     * previous `@Singleton @Provides` before `JettyService.startAsync().awaitHealthy()` had
     * populated `httpServerUrl`, producing a `NullPointerException` at
     * `baseUrl(jettyService.httpServerUrl)`. Deferring the read alone is not enough —
     * `@BeforeEach`/parameterized scenarios can fire an RPC while `JettyService` is still
     * mid-`startUp()` — so we block on [JettyService.awaitRunning] inside the lazy. We
     * deliberately wait on the single dependency rather than `ServiceManager.awaitHealthy()`
     * because the latter fails fast if any unrelated service (e.g. `TestMigratorService`)
     * has failed — but a Jetty-backed RPC client only needs Jetty itself to be running.
     */
    @Singleton
    @Provides
    internal fun buildGrpcClient(
        @ForCatalogsTestRPCClients httpClientBuilder: OkHttpClient.Builder,
        jettyServiceProvider: Provider<JettyService>,
    ): CatalogsInventoryRPCServiceClient {
        val underlyingGrpcClient: GrpcClient by lazy {
            val jettyService = jettyServiceProvider.get()
            jettyService.awaitRunning()
            GrpcClient.Builder()
                .client(httpClientBuilder.build())
                .baseUrl(jettyService.httpServerUrl)
                .build()
        }
        val lazyGrpcClient = object : GrpcClient() {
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
        return GrpcCatalogsInventoryRPCServiceClient(lazyGrpcClient)
    }
}
