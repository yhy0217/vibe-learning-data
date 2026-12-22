package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductEvent
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shop_integration.link.brand.BrandActiveShopifyIntegrationCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates Faire-side brand product changes into shop-integration's local mirror ([DbFaireBrandProduct]) so a
 * brand's connected commerce platform (today, Shopify) can be kept in sync with the brand's Faire catalog.
 *
 * Filtering: an event is consumed only when the brand has an active Shopify integration. Marked [Priority.CRITICAL]
 * because Shopify-connected brands depend on this mirror staying current — the SLO lives in an automated monitor that
 * selects on this annotation.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@EndpointPriority(Priority.CRITICAL)
internal class ProductEventConsumer @Inject internal constructor(
    private val brandActiveShopifyIntegrationCache: BrandActiveShopifyIntegrationCache,
) : BatchReplicatedExposedEntityEventConsumer<DbFaireBrandProduct, ProductEvent, PRODUCT>() {

    override fun shouldConsume(event: ProductEvent): Boolean {
        return brandActiveShopifyIntegrationCache.hasActiveShopifyIntegration(event.brandToken)
    }
}
