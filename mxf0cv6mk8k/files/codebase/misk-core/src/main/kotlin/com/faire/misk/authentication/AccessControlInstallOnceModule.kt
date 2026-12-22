package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessControlModule

internal object AccessControlInstallOnceModule : KAbstractModule() {
    override fun configure() {
        install(AccessControlModule())
    }
}
