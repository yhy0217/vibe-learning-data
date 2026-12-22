package com.faire.catalogs.products.inventory

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.GrpcCatalogsInventoryRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.ForS2sRpcClient
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.inject.keyOf
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsServiceRPCInventoryClientModule : KAbstractModule() {
    override fun configure() {
        install(InventoryServiceClientDetailsModule)
        // Make the default client the one that actually RPCs to catalogs so that with no other work, services can
        // simply inject the client unannotated.
        // If you need to wrap or fake the client, override this module in your service's injector.
        // For tests, prefer using the catalogs-owned fake binding
        // `FakeBackendCatalogsInventoryServiceClientModule` from test fixtures rather than creating
        // a service-local fake implementation.
        bind<CatalogsInventoryRPCServiceClient>().to(keyOf<CatalogsInventoryRPCServiceClient, ForS2sRpcClient>())
        bind<InventoryServiceClient>().to<RPCCatalogsInventoryServiceClient>()
    }

    @Singleton
    @Provides
    @ForS2sRpcClient
    internal fun providesCatalogsMigratingApisServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsInventoryRPCServiceClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsInventoryRPCServiceClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
