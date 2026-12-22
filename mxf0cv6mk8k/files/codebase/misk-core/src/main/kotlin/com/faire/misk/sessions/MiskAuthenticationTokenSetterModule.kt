package com.faire.misk.sessions

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.AuthenticationTokenSetterService
import com.faire.core.session.SessionSettings
import com.faire.settings.definitions.registry.bindSettingsCollections

object MiskAuthenticationTokenSetterModule : KAbstractModule() {
    override fun configure() {
        bind<AuthenticationTokenSetterService>().to<RealMiskAuthenticationTokenSetterService>()

        binder().bindSettingsCollections(
            SessionSettings,
        )
    }
}
