package com.faire.product.attribute_coverage.test_rule

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.client.TestShopIntegrationClientModule

internal object FakeRetailersPosInternalClientModule : KAbstractModule() {
    override fun configure() {
        install(TestShopIntegrationClientModule())
    }
}
