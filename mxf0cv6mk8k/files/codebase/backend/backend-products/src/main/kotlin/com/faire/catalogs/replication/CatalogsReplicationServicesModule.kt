package com.faire.catalogs.replication

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.core.misk.inject.KAbstractModule

internal object CatalogsReplicationServicesModule : KAbstractModule() {
    override fun configure() {
        bind<EnsureProductReplicationFromCatalogsService>().to<RealEnsureProductReplicationFromCatalogsService>()
    }
}
