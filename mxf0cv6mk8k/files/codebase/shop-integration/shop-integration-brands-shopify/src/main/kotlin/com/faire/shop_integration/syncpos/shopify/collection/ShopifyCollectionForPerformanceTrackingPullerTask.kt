package com.faire.shop_integration.syncpos.shopify.collection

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

@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
@Singleton
internal class ShopifyCollectionForPerformanceTrackingPullerTask @Inject internal constructor(
    private val transactor: Transactor,
) : SteadySyncTask<RETAILER_POS_BRAND_LINK, ShopifyCollectionForPerformanceTrackingPullerJob>(
    syncConfig = ShopifyCollectionForPerformanceTrackingPullerConfig,
) {
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveBrandLinkCount(session)
        }
    }

    override fun getTokensToSync(limit: Int, minEnqueueTime: Instant): Set<Token<RETAILER_POS_BRAND_LINK>> {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.getEnqueuableBrandLinkTokensForShopifySalesChannelBrands(
                session = session,
                syncConfig = syncConfig,
                minEnqueueTime = minEnqueueTime,
                maxResults = limit,
            )
        }
    }

    override fun createJobForToken(token: Token<RETAILER_POS_BRAND_LINK>):
        ShopifyCollectionForPerformanceTrackingPullerJob {
        return ShopifyCollectionForPerformanceTrackingPullerJob(token)
    }
}
