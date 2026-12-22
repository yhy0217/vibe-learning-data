package com.faire.catalogs.bulk_products

import com.faire.catalogs.events.BulkProductsMigratingEntityOwnershipChecker
import com.faire.catalogs.events.BulkProductsMigratingPublishableEntityPrePublishEventFilter
import com.faire.core.event.PrePublishEventFilter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.MigratingEntityOwnershipChecker

object BulkProductsMigratingModule : KAbstractModule() {
    override fun configure() {
        bind<BulkProductsServiceSourceChecker>()
            .to<RealBulkProductsServiceSourceChecker>()

        bindSet<PrePublishEventFilter> {
            to<BulkProductsMigratingPublishableEntityPrePublishEventFilter>()
        }

        bindSet<MigratingEntityOwnershipChecker> {
            to<BulkProductsMigratingEntityOwnershipChecker>()
        }
    }
}
