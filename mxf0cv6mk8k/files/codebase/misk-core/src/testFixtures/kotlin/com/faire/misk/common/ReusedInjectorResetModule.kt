package com.faire.misk.common

import com.faire.common.test.TestSetupTeardownHook
import com.faire.core.misk.inject.KAbstractModule
import com.faire.test.ResettableFakeModule
import com.faire.test.TestSetupTeardownCallbacksModule

object ReusedInjectorResetModule : KAbstractModule() {
    override fun configure() {
        install(ResettableFakeModule)
        bindSet<TestSetupTeardownHook> { to<ReusedInjectorStateResetHook>() }
        install(TestSetupTeardownCallbacksModule)
    }
}
