package com.faire.shipments.events

import com.faire.core.event.replication.BlockUpdatingReplicatedEntitiesModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityProductAreaOverride
import com.faire.multi_services.MigratingSourceOfTruthChecker

object ShippingMigratingWriteEnforcementModule : KAbstractModule() {
    override fun configure() {
        install(BlockUpdatingReplicatedEntitiesModule)

        bindTypeLiteral<MigratingSourceOfTruthChecker<DbShippingMigratingReplicatedEntity<*>>>()
            .to<RealShippingMigratingSourceOfTruthChecker>()

        bindSet<MigratingEntityOwnershipChecker> {
            to<ShippingMigratingEntityOwnershipChecker>()
        }

        bindSet<MigratingEntityProductAreaOverride> {
            to<ShippingMigratingEntityProductAreaOverride>()
        }
    }
}
