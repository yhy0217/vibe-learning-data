package com.faire.core.event.e2e

import com.faire.core.lifecycle.RunningServiceModule
import com.faire.core.misk.inject.KAbstractModule

/** Module to set up E2E at startup for non-monolith services. */
object E2EStartupModule : KAbstractModule() {
    override fun configure() {
        install(RunningServiceModule<E2EStartupEventListener>())
    }
}
