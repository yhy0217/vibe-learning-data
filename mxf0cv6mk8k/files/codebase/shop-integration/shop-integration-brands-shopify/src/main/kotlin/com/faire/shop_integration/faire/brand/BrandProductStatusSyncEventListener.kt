package com.faire.shop_integration.faire.brand

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.product.status.BrandProductStatusSyncService
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class BrandProductStatusSyncEventListener @Inject internal constructor(
    private val brandProductStatusSyncService: BrandProductStatusSyncService,
) : PosSyncEventListener {
    @Trace
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        if (!brandProductStatusSyncService.shouldTriggerStatusSyncForProductUpdate(
                posLinkToken,
                posProductId,
                posProductChangeSet,
            )
        ) {
            return
        }

        brandProductStatusSyncService.triggerProductStatusSyncFor(
            posLinkToken = posLinkToken,
            posProductIds = listOf(posProductId),
        )
    }
}
