package com.faire.misk.authentication

import com.faire.capabilities.CapabilitiesClient
import com.faire.core.misk.inject.KAbstractModule

object SsoCapabilitiesClientModule : KAbstractModule() {
    override fun configure() {
        newSetBinder<SsoTeamsConfiguration>()
        bind<CapabilitiesClient>().to<SsoCapabilitiesClient>()
    }
}
