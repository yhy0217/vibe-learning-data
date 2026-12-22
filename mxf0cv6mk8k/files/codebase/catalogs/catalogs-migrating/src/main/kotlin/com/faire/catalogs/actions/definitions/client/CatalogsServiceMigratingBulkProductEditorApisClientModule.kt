package com.faire.catalogs.actions.definitions.client

import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.catalogs.proto.GrpcCatalogsRPCServiceMigratingApisClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CatalogsServiceMigratingBulkProductEditorApisClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsServiceMigratingBulkProductEditorApisClient>()
            .to<RPCCatalogsServiceMigratingBulkProductEditorApisClientAdapter>()
    }

    @Singleton
    @Provides
    internal fun providesCatalogsMigratingApisServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CatalogsRPCServiceMigratingApisClient {
        val catalogsBaseUrl = configVars.getString(BackendConfigKey.CATALOGS_BASE_URL)
        return GrpcCatalogsRPCServiceMigratingApisClient(s2sGrpcClientFactory.create(catalogsBaseUrl))
    }
}
