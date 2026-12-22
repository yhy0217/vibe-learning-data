package com.faire.test.shop_integration

import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.fake.taxonomy.EventBasedTaxonomyAttributeValueProviderModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.ReplicationBasedProductBuilderModule
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.http.ForS2sRpcClient
import com.faire.core.misk.inject.KAbstractModule
import com.faire.test.shop_integration.clients.catalogs.FakeCatalogsServiceClient
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Provides test implementations of CatalogsRPCServiceClient.
 * Install this module when using CatalogsServiceClientModule in integration tests.
 */
internal object TestCatalogsServiceClientDependenciesModule : KAbstractModule() {
    override fun configure() {
        install(EventBasedTaxonomyAttributeValueProviderModule)
        install(FakeCatalogsRPCServiceClientDependenciesModule)
        install(ReplicationBasedProductBuilderModule)

        bind<CatalogsRPCServiceClient>().annotatedWith<ForS2sRpcClient>().to<FakeCatalogsServiceClient>()
    }

    @Provides
    @Singleton
    @Named("CatalogRpcRecorder")
    internal fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
        return FakeRpcClientRequestRecorder()
    }
}
