package com.faire.core.event.replication

import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityProductAreaOverride

object ReplicatedEntityWriteEnforcerModule : KAbstractModule() {
    override fun configure() {
        bind<ReplicatedEntityWriteEnforcer>().to<RealReplicatedEntityWriteEnforcer>()

        // Ensure that the Set itself can be injected as empty.
        // Then specific services can add their own implementation.
        bindSet<MigratingEntityOwnershipChecker> {}
        bindSet<MigratingEntityProductAreaOverride> {}
    }
}
