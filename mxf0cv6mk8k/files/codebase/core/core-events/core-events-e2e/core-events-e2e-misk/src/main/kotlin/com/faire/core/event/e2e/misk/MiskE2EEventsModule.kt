package com.faire.core.event.e2e.misk

import com.faire.core.event.e2e.RealInternalE2EEventsClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import misk.web.NetworkInterceptor

@TagProductArea(ProductArea.E2E)
object MiskE2EEventsModule : KAbstractModule() {
    override fun configure() {
        install(RealInternalE2EEventsClientModule)

        multibind<NetworkInterceptor.Factory>().to<E2EEventConsumptionNetworkInterceptor.Factory>()
    }
}
