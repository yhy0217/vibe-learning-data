package com.faire.products.inventory.test_rule

import com.faire.brand.BrandSignUpFeatureTestModule
import com.faire.catalogs.products.inventory.InventoryServiceClientDetailsModule
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.orders.brand_orders.fulfillment_state.BrandOrderFulfillmentInventoryModule
import com.faire.orders.brand_orders.test_rule.ScenarioThreeTestModule
import com.faire.pdp.attributes.test_rule.ProductDetailPageOrderFlowFeatureTestModule
import com.faire.products.inventory.InventoryOnHandFetcherModule
import com.faire.test.feature.FeatureTestModule

object InventoryFeatureTestModule : FeatureTestModule(
    includes = listOf(
        BrandOrderFulfillmentInventoryModule,
        BrandSignUpFeatureTestModule,
        InventoryOnHandFetcherModule,
        InventoryServiceClientDetailsModule,
        ProductDetailPageOrderFlowFeatureTestModule,
        ScenarioThreeTestModule,
        ServiceEventFixtureModule,
    ),
)
