package com.faire.catalogs.client

import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.catalogs.proto.lead_time.GrpcCatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.ForS2sRpcClient
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.inject.keyOf
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsLeadTimeServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsMigratingLeadTimeApiRPCServiceClient>().to(
            keyOf<CatalogsMigratingLeadTimeApiRPCServiceClient, ForS2sRpcClient>(),
        )
    }

    @Singleton
    @Provides
    @ForS2sRpcClient
    internal fun providesCatalogsMigratingLeadTimeApiRPCServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsMigratingLeadTimeApiRPCServiceClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsMigratingLeadTimeApiRPCServiceClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
