package com.faire.unlisted_products

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GrpcCatalogsRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
    }

    @Singleton
    @Provides
    internal fun providesCatalogsRPCServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsRPCServiceClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsRPCServiceClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
