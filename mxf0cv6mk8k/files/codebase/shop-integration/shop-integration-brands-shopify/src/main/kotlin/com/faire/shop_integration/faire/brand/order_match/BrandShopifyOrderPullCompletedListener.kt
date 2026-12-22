package com.faire.shop_integration.faire.brand.order_match

import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchChecker
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullCompletedListener
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class BrandShopifyOrderPullCompletedListener @Inject internal constructor(
    private val shopifyBrandOrderMatchChecker: ShopifyBrandOrderMatchChecker<DbPosOrder>,
) : ShopifyOrderPullCompletedListener {
    override fun onOrderPullCompleted(posLinkId: Id<DbPosLink>, completedAt: Instant) {
        shopifyBrandOrderMatchChecker.markRemainingAsFailed(posLinkId, completedAt)
    }
}
