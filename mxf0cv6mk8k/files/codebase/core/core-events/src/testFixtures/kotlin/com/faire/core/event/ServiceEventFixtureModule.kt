package com.faire.core.event

import com.faire.common.StatefulFakeTokenGeneratorModule
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.stateful_fake.StatefulFakeModule

object ServiceEventFixtureModule : KAbstractModule() {
    override fun configure() {
        bind<ServiceEventFixture>()
        bindSet<ResettableFake> { to<ServiceEventFixture>() }
        install(object : StatefulFakeModule() {
            override fun configure() {
                install(TestAudienceProfileDynamoModule)
                install(StatefulFakeTokenGeneratorModule)
                bindFake<ServiceEventFixture>()
            }
        })
    }
}
