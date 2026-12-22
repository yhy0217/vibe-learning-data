package com.faire.test.shop_integration.integration

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.logging.LoggerExtensions.testAction
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionDeleterTask
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerTask
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionPullerTask
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterTask
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerTask
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerTask
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

@Singleton
class ShopifyIntegrationTester @Inject internal constructor(
    private val testTaskRunner: TestTaskRunner,
) : IntegrationTester {
    /**
     * Perhaps we should replace this explicit list with a registry via an interface & guice bindings,
     * that way we won't have unbound data pullers.
     */
    override fun runPullTasks() {
        logger.testAction { "Pulling from Shopify" }

        testTaskRunner.runTask<ShopifyProductDeleterTask>()
        testTaskRunner.runTask<ShopifyCollectionDeleterTask>()
        testTaskRunner.runTask<ShopifyLocationPullerTask>()
        testTaskRunner.runTask<ShopifyProductPullerTask>()
        testTaskRunner.runTask<ShopifyCollectionPullerTask>()
        testTaskRunner.runTask<ShopifyOrderPullerTask>()
        testTaskRunner.runTask<ShopifyInventoryLevelPullerTask>()
        testTaskRunner.runTask<ShopifyInventoryByLocationDeleterTask>()
        testTaskRunner.runTask<ShopifyCollectionForPerformanceTrackingPullerTask>()
    }
}
