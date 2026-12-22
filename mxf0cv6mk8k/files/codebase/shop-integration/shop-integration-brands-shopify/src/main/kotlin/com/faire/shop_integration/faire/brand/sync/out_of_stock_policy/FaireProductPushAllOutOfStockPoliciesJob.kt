package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.content_sync.Cursor
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentSyncQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.QueryResults
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BATCH_SIZE = 100

internal data class FaireProductPushAllOutOfStockPoliciesJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Fans out a FaireProductOutOfStockPolicyChangedJob for every matched Shopify product of a brand that opted in
        to out-of-stock policy sync, so the brand's existing catalog picks up its current Shopify policy. Published by
        ResyncOutOfStockPolicyBackfill. Products with a variant whose policy has not been pulled yet are skipped; the
        next pull that stores their policy triggers the push on its own.
    """,
    failureImpact = """
        Existing Faire products keep their previous allowSalesWhenOutOfStock until a variant policy changes in
        Shopify. The job can be re-run safely. No financial impact.
    """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class FaireProductPushAllOutOfStockPoliciesJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductPushAllOutOfStockPoliciesJob>() {
    override fun handleInTokenScope(job: FaireProductPushAllOutOfStockPoliciesJob): JobRun {
        val skipReason = resolveSkipReason()
        if (skipReason != null) {
            return JobRun.skip(skipReason)
        }

        var cursor: Cursor = Cursor.Start
        while (cursor !is Cursor.End) {
            val (nextCursor, jobs) = transactor.callReplicaReadOnly { session ->
                val page = getPosProductIdsPage(session, cursor)
                page.cursor to page.posProductIds
                    .filter { posProductId -> hasStoredPolicyForAllVariants(session, posProductId) }
                    .map { posProductId ->
                        FaireProductOutOfStockPolicyChangedJob(
                            brandLinkToken = brandLinkScoping.brandLinkToken,
                            posProductId = posProductId,
                        )
                    }
            }
            jobPublisher.publishInBatch(jobs)
            cursor = nextCursor
        }
        return JobRun.done()
    }

    private fun resolveSkipReason(): String? {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            when {
                !settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918) ->
                    "ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918 is off for this brand."
                !dbBrandLink.outOfStockPolicySync -> "Brand has not opted in to out-of-stock policy sync."
                else -> null
            }
        }
    }

    private fun hasStoredPolicyForAllVariants(session: ReadSession, posProductId: Id<DbPosProduct>): Boolean {
        return session.load(posProductId).undeletedOptions.all { it.sellsWhenOutOfStock != null }
    }

    private fun getPosProductIdsPage(session: ReadSession, cursor: Cursor): QueryResults {
        return when (cursor) {
            Cursor.Start -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsFirstPage(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                minId = Id.of(0),
                batchSize = BATCH_SIZE,
            )

            is Cursor.NextPageCursor -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsNextPage(
                session = session,
                nextPageCursor = cursor,
            )

            Cursor.End -> throw IllegalStateException("cannot get page after Cursor.End")
        }
    }
}
