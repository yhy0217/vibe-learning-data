package com.faire.misk.validation

import com.faire.core.misk.inject.KAbstractModule
import com.faire.validation.interceptor.RealValidationExecutor
import com.faire.validation.interceptor.ValidationExecutor
import misk.ApplicationInterceptor

/**
 * Module that enables validation for Misk endpoints.
 * [com.faire.misk.FaireMiskServiceModule] installs it for every Misk service; install it directly only in
 * injectors built without that module, such as test modules.
 */
class ValidationModule : KAbstractModule() {
    override fun configure() {
        bind<ValidationExecutor>().to<RealValidationExecutor>()
        multibind<ApplicationInterceptor.Factory>().to<RequestValidationInterceptor.Factory>()
    }
}
