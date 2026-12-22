package com.faire.shop_integration.syncpos.events

import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class PosProductOptionPriceChangedEventJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val posLinkScoping: PosLinkScoping,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_LINK, PosProductOptionPriceChangedEventJob>() {

    override fun handleInTokenScope(job: PosProductOptionPriceChangedEventJob): JobRun {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkScoping.posLinkId)
                ?: return@callReplicaReadOnly JobRun.skip("No brand link to sync products for")

            if (!dbBrandLink.pushPrices) {
                return@callReplicaReadOnly JobRun.skip("Price sync not enabled")
            }

            val optionMatchIdsByProductIds = BrandProductOptionMatchQueries.getProductIdsAndOptionMatchIdsByPosOptionIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = job.optionIds,
            )

            val jobs = optionMatchIdsByProductIds.map { (productId, optionMatchIds) ->
                FaireBrandPricePusherJob(
                    identifierToken = dbBrandLink.token,
                    faireProductId = productId,
                    optionMatchIds = optionMatchIds.toSet(),
                )
            }
            jobPublisher.publishInBatch(jobs)

            JobRun.done()
        }
    }
}
