package com.faire.catalogs.client

import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.core.misk.inject.KAbstractModule

/**
 * Provides [FakeCatalogsRPCServiceMigratingApisClient] to setup mocked behaviour for tests.
 */
internal object FakeCatalogsServiceMigratingApisClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsRPCServiceMigratingApisClient>().to<FakeCatalogsRPCServiceMigratingApisClient>()
    }
}
