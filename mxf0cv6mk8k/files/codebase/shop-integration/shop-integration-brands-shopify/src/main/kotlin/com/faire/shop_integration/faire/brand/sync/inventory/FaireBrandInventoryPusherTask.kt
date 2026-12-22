package com.faire.shop_integration.faire.brand.sync.inventory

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
 * This task enqueues [FaireBrandInventoryPusherJob] for all Shopify-integrated brands, which pushes product inventory
 * data from retailers-pos to Faire backend.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class FaireBrandInventoryPusherTask @Inject internal constructor(
    private val transactor: Transactor,
) : SteadySyncTask<BRAND, FaireBrandInventoryPusherJob>(
    syncConfig = FaireBrandInventoryPusherConfig,
) {
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveBrandTokensCount(
                session = session,
                requireInventorySyncEnabled = true,
            )
        }
    }

    override fun getTokensToSync(limit: Int, minEnqueueTime: Instant): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.getEnqueuableBrandTokens(
                session = session,
                syncConfig = syncConfig,
                minEnqueueTime = minEnqueueTime,
                requireInventorySyncEnabled = true,
                maxResults = limit,
            )
        }
    }

    override fun createJobForToken(token: Token<BRAND>): FaireBrandInventoryPusherJob {
        return FaireBrandInventoryPusherJob(token)
    }
}
