package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ResyncFaireBrandInventoryOnOrderCancellationJob(
    override val identifierToken: Token<BRAND>,
    val brandOrderToken: Token<BRAND_ORDER>,
    val faireProductOptionTokens: List<Token<PRODUCT_OPTION>>,
) : TokenContextJob<BRAND>

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class ResyncFaireBrandInventoryOnOrderCancellationJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<BRAND, ResyncFaireBrandInventoryOnOrderCancellationJob>() {

    override fun handleInTokenScope(job: ResyncFaireBrandInventoryOnOrderCancellationJob): JobRun {
        val brandToken = brandLinkScoping.faireBrandToken

        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)

            if (!dbBrandLink.push_orders) {
                return@callReplicaReadOnly JobRun.skip("Order sync not enabled for brand $brandToken")
            }

            if (!dbBrandLink.inventory_sync_enabled) {
                return@callReplicaReadOnly JobRun.skip("Inventory sync not enabled for brand $brandToken")
            }

            val posOptionIds = findMatchedPosOptionIds(session, job.faireProductOptionTokens)

            if (posOptionIds.isEmpty()) {
                return@callReplicaReadOnly JobRun.skip(
                    "No matched POS product options found for brand order ${job.brandOrderToken}",
                )
            }

            jobPublisher.publish(
                PushFaireBrandInventoryForPosOptionsJob(
                    identifierToken = brandLinkScoping.brandLinkToken,
                    posProductOptionIds = posOptionIds,
                    triggeredBy = FaireInventoryUpdater.InventoryPushType.ORDER_CANCELLED,
                ),
            )
            JobRun.done(
                "Published inventory resync for ${posOptionIds.size} POS product options " +
                    "from cancelled brand order ${job.brandOrderToken}",
            )
        }
    }

    private fun findMatchedPosOptionIds(
        session: ReadSession,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<Id<DbPosProductOption>> {
        if (faireOptionTokens.isEmpty()) return listOf()

        return BrandProductOptionMatchQueries.findMatchedPosOptionIdsByFaireOptionTokens(
            session = session,
            brandLinkId = brandLinkScoping.brandLinkId,
            faireOptionTokens = faireOptionTokens,
        )
    }
}
