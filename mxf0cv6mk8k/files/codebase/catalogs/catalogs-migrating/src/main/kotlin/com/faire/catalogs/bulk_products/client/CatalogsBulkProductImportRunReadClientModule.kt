package com.faire.catalogs.bulk_products.client

import com.faire.catalogs.proto.bulk_products.CatalogsBulkProductImportRunReadApiRPCServiceClient
import com.faire.catalogs.proto.bulk_products.GrpcCatalogsBulkProductImportRunReadApiRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsBulkProductImportRunReadClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsBulkProductImportRunReadClient>().to<RPCCatalogsBulkProductImportRunReadClientAdapter>()
    }

    @Singleton
    @Provides
    internal fun provideRpcClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsBulkProductImportRunReadApiRPCServiceClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsBulkProductImportRunReadApiRPCServiceClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
