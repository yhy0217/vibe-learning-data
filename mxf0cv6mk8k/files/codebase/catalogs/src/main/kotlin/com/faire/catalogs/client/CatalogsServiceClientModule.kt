package com.faire.catalogs.client

import com.faire.catalogs.client.events.BackorderProductOptionsEvent
import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GrpcCatalogsRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.EventPublisherModule
import com.faire.core.http.ForS2sRpcClient
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.inject.keyOf
import com.faire.core.misk.inject.KAbstractModule
import com.faire.entities.RealInternalEntityClientModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
        // Make the default client the one that actually RPCs to catalogs so that with no other work, services can
        // simply inject the client unannotated.
        // If you need to wrap or fake the client, override this module in your service's injector.
        bind<CatalogsRPCServiceClient>().to(keyOf<CatalogsRPCServiceClient, ForS2sRpcClient>())
        install(RealInternalEntityClientModule)
        install(EventPublisherModule.create<BackorderProductOptionsEvent>())
        install(EventPublisherModule.create<DiscontinueProductOptionsEvent>())
    }

    @Singleton
    @Provides
    @ForS2sRpcClient
    internal fun providesCatalogsRPCServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsRPCServiceClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsRPCServiceClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
