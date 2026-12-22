package com.faire.shipping.client.fulfillment

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule

object FakeShippingServiceFulfillmentClientModule : KAbstractModule() {
    override fun configure() {
        bind<ShippingServiceFulfillmentClient>().to<FakeShippingServiceFulfillmentClient>()
        bindSet<ResettableFake> { to<FakeShippingServiceFulfillmentClient>() }
    }
}
