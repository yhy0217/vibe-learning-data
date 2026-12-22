package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.stateful_fake.StatefulFakeModule

/**
 * Registers [TestSetupHelper] as a [com.faire.stateful_fake.StatefulFake] so
 * [com.faire.scenario.TestScenarioRunner] snapshots and restores its state.
 */
internal object TestSetupHelperStatefulFakeModule : KAbstractModule() {
    override fun configure() {
        install(object : StatefulFakeModule() {
            override fun configure() {
                bindFake<TestSetupHelper>()
            }
        })
    }
}
