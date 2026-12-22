package com.faire.misk.validation

import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.validation.interceptor.ValidationExecutor
import misk.ApplicationInterceptor

class ValidationTestModule : KAbstractModule() {
    override fun configure() {
        bind<ValidationExecutor>().to<FakeValidationExecutor>()
        multibind<ApplicationInterceptor.Factory>().to<RequestValidationInterceptor.Factory>()

        install(NoopStringTranslatorModule)
    }
}
