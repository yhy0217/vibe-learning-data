package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job that pushes new orders to the POS.
 */
internal data class ShopifyBrandOrderPusherJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    override val syncAll: Boolean = false,
) : SyncJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class ShopifyBrandOrderPusherJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val timestampIteratorManager: TimestampIteratorManager,
    private val shopifyBrandOrderPushService: ShopifyBrandOrderPushService,
) : SyncJobHandler<RETAILER_POS_BRAND_LINK, ShopifyBrandOrderPusherJob>(
    syncConfig = ShopifyBrandOrderPusherConfig,
) {
    override fun handleSyncJob(job: ShopifyBrandOrderPusherJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        shopifyBrandOrderPushService.pushOrders()
        timestampIteratorManager.setForwardWithLag(job, syncConfig.uniqueIdentifierName, clock.currentInstant())
        return JobRun.done()
    }
}
