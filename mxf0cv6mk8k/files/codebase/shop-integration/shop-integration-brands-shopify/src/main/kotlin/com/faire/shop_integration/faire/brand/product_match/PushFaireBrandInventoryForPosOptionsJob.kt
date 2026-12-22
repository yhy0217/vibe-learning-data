package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class PushFaireBrandInventoryForPosOptionsJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductOptionIds: List<Id<DbPosProductOption>>,
    val triggeredBy: FaireInventoryUpdater.InventoryPushType,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class PushFaireBrandInventoryForPosOptionsJobHandler @Inject internal constructor(
    private val faireInventoryUpdater: FaireInventoryUpdater,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushFaireBrandInventoryForPosOptionsJob>() {
    override fun handleInTokenScope(job: PushFaireBrandInventoryForPosOptionsJob): JobRun {
        if (!faireInventoryUpdater.shouldPushInventoryForBrandLink()) {
            return JobRun.done()
        }

        val posOptionIdsByProduct = faireInventoryUpdater.groupPosOptionIdsByProduct(job.posProductOptionIds)
        if (posOptionIdsByProduct.isNotEmpty()) {
            jobPublisher.publishInBatch(
                posOptionIdsByProduct.map { (productToken, posOptionIds) ->
                    PushFaireBrandInventoryForPosOptionsByProductJob(
                        identifierToken = job.identifierToken,
                        productToken = productToken,
                        posProductOptionIds = posOptionIds,
                        triggeredBy = job.triggeredBy,
                    )
                },
            )
        }
        return JobRun.done()
    }
}
