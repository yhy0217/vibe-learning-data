package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.web.NetworkInterceptor

class RequiresMfaModule : KAbstractModule() {
    override fun configure() {
        multibind<NetworkInterceptor.Factory>().to<RequiresMfaInterceptorFactory>()
    }
}
