package com.faire.catalogs.products.inventory

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

object FakeCatalogsInventoryServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsInventoryRPCServiceClient>().to<FakeCatalogsInventoryRPCServiceClient>()

        // Most services only care about AvailableInventoryChangeEvent, so noop consume these ones.
        install(InventoryServiceEventNoopModule)
    }

    @Provides
    @Singleton
    @Named("CatalogInventoryRpcRecorder")
    internal fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
        return FakeRpcClientRequestRecorder()
    }
}
