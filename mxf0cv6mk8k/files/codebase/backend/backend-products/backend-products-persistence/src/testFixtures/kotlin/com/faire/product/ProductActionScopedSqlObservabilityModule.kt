package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ActionScopedSqlObservabilityModule

internal object ProductActionScopedSqlObservabilityModule : KAbstractModule() {
    override fun configure() {
        install(ActionScopedSqlObservabilityModule())
    }
}
