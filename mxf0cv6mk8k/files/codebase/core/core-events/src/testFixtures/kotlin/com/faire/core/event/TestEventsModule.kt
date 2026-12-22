package com.faire.core.event

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.datadog.FakeDatadogApiModule

class TestEventsModule : KAbstractModule() {
    override fun configure() {
        install(EventEmptyMapBindingsModule)
        install(DynamoChangeEventTypeAdapterModule)

        bind<EventBus>().to<TestEventBus>()

        install(FakeDatadogApiModule)
        install(ServiceEventFixtureModule)

        bind<EventRetryExecutor>().to<RealEventRetryExecutor>()

        bindSet<ResettableFake> {
            to<TestEventBus>()
        }
    }
}
