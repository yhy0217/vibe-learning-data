package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.syncjobs.tasks.SteadySyncTask
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

/**
 * This task enqueues [FaireBrandOrderPullerJob] for all Shopify-integrated brands, which pulls orders from Faire
 * backend to retailers-pos.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class FaireBrandOrderPullerTask @Inject internal constructor(
    private val transactor: Transactor,
) : SteadySyncTask<BRAND, FaireBrandOrderPullerJob>(
    syncConfig = FaireBrandOrderPullerConfig,
) {
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveBrandTokensCount(session)
        }
    }

    override fun getTokensToSync(limit: Int, minEnqueueTime: Instant): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.getEnqueuableBrandTokens(
                session = session,
                syncConfig = syncConfig,
                minEnqueueTime = minEnqueueTime,
                maxResults = limit,
                requireInventorySyncEnabled = false,
            )
        }
    }

    override fun createJobForToken(token: Token<BRAND>): FaireBrandOrderPullerJob = FaireBrandOrderPullerJob(token)
}
