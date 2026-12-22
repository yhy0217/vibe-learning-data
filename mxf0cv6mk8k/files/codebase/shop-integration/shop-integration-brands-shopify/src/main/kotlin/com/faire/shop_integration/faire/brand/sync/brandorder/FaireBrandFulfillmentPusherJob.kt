package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

internal data class FaireBrandFulfillmentPusherJob(
    override val identifierToken: Token<BRAND>,
    override val syncAll: Boolean = false,
) : SyncJob<BRAND>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class FaireBrandFulfillmentPusherJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val brandLinkScoping: BrandLinkScoping,
    private val clock: Clock,
) : SyncJobHandler<BRAND, FaireBrandFulfillmentPusherJob>(
    syncConfig = FaireBrandFulfillmentPusherConfig,
) {
    override fun handleSyncJob(job: FaireBrandFulfillmentPusherJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        val updatedSince =
            if (job.syncAll) {
                null
            } else {
                clock.currentInstant().minus(Duration.ofDays(FaireBrandFulfillmentPusherConfig.LOOKBACK_DAYS))
            }

        val posOrderIds =
            transactor.callPrimaryReadOnly { session ->
                ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, brandLinkScoping.brandLinkToken)
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, brandLinkScoping.posLinkId)
                    ?: return@callPrimaryReadOnly null
                if (
                    dbBrandLink.fulfillmentSyncPreference != FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE &&
                    dbBrandLink.fulfillmentSyncPreference != FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
                ) {
                    return@callPrimaryReadOnly null
                }
                if (!dbBrandLink.push_orders) {
                    return@callPrimaryReadOnly null
                }
                PosOrderFulfillmentQueries.findDistinctPosOrderIdsByPosLinkIdUpdatedSince(
                    session = session,
                    posLinkId = brandLinkScoping.posLinkId,
                    updatedSince = updatedSince,
                )
            } ?: return JobRun.done()

        jobPublisher.publishInBatch(
            posOrderIds.map { posOrderId ->
                PushSingleFaireBrandOrderFulfillmentJob(
                    identifierToken = brandLinkScoping.brandLinkToken,
                    posOrderId = posOrderId,
                )
            },
        )

        return JobRun.done()
    }
}
