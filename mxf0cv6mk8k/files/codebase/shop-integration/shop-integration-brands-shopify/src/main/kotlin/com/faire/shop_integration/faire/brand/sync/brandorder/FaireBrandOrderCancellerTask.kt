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
 * This task enqueues [FaireBrandOrderCancellerJob] for all Shopify-integrated brands, which pushes order cancellations
 * from retailers-pos to Faire backend.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class FaireBrandOrderCancellerTask @Inject internal constructor(
    private val transactor: Transactor,
) : SteadySyncTask<BRAND, FaireBrandOrderCancellerJob>(
    syncConfig = FaireBrandOrderCancellerConfig,
) {
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveBrandTokensCount(
                session = session,
            )
        }
    }

    override fun getTokensToSync(limit: Int, minEnqueueTime: Instant): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.getEnqueuableBrandTokens(
                session = session,
                syncConfig = syncConfig,
                minEnqueueTime = minEnqueueTime,
                maxResults = limit,
            )
        }
    }

    override fun createJobForToken(token: Token<BRAND>): FaireBrandOrderCancellerJob {
        return FaireBrandOrderCancellerJob(token)
    }
}
