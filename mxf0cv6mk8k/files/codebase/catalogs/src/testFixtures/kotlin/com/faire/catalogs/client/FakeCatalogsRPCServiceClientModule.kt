package com.faire.catalogs.client

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer
import com.faire.catalogs.client.fake.MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Binds [CatalogsRPCServiceClient] to [FakeCatalogsRPCServiceClient] together with the recorder and resettable
 * servers it relies on.
 */
object FakeCatalogsRPCServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsRPCServiceClient>().to<FakeCatalogsRPCServiceClient>()

        bindSet<ResettableFake> {
            to<FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer>()
        }
        bindSet<ResettableFake> {
            to<FakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer>()
        }
        bindSet<ResettableFake> {
            to<MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer>()
        }
    }

    @Provides
    @Singleton
    @Named("CatalogRpcRecorder")
    internal fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
        return FakeRpcClientRequestRecorder()
    }
}
