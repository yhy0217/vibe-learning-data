package com.faire.layout.events

import com.faire.core.event.PrePublishEventFilter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.MigratingEntityOwnershipChecker

internal object LayoutMigratingEntityModule : KAbstractModule() {
    override fun configure() {
        bindSet<PrePublishEventFilter> {
            to<LayoutMigratingPublishableEntityPrePublishEventFilter>()
        }

        bindSet<MigratingEntityOwnershipChecker> {
            to<LayoutMigratingEntityOwnershipChecker>()
        }
    }
}
