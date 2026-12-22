package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.syncjobs.tasks.SteadySyncTask
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

/**
 * This task enqueues [ShopifyBrandOrderPusherJob] for all Shopify-integrated brands, which pushes order data from
 * retailers-pos to Shopify.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class ShopifyBrandOrderPusherTask @Inject internal constructor(
    private val transactor: Transactor,
) : SteadySyncTask<RETAILER_POS_BRAND_LINK, ShopifyBrandOrderPusherJob>(ShopifyBrandOrderPusherConfig) {
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveBrandLinkCount(session)
        }
    }

    override fun getTokensToSync(limit: Int, minEnqueueTime: Instant): Set<Token<RETAILER_POS_BRAND_LINK>> {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.getEnqueuableBrandLinkTokens(session, syncConfig, minEnqueueTime, limit)
        }
    }

    override fun createJobForToken(token: Token<RETAILER_POS_BRAND_LINK>): ShopifyBrandOrderPusherJob {
        return ShopifyBrandOrderPusherJob(token)
    }
}
