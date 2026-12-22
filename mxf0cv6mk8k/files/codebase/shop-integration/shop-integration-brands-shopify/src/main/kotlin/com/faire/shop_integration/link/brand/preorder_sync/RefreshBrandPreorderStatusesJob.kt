package com.faire.shop_integration.link.brand.preorder_sync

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
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.content_sync.Cursor
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentSyncQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.QueryResults
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class RefreshBrandPreorderStatusesJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Fans out a RefreshPosProductPreorderStatusJob for every matched, active Shopify product of a brand after the
        brand saves preorder sync settings that change how its variants are classified (switching to sync as
        preorder, or changing its selected signal sources or keywords). Pages through the products in short
        read-only transactions of 100 products. Then marks as unmatched, in transactions of 500 rows, the brand's
        preorder_sync_classified_product_options rows whose Faire option is no longer matched to an undeleted Shopify
        variant of an active product, for example after the variant or product was deleted, archived, set to draft
        or unmatched.
    """,
    failureImpact = """
        The brand's products keep their previous preorder classification until each product's next signal-source
        change or the next settings save, and stale classified options stay classified as preorders until the next
        successful run.
        The job can be re-run safely. Nothing is written to Faire.
    """,
)
@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class RefreshBrandPreorderStatusesJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    private val enabledPreorderSyncSettingFinder: EnabledPreorderSyncSettingFinder,
    private val preorderClassifiedProductOptionPersistor: PreorderClassifiedProductOptionPersistor,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, RefreshBrandPreorderStatusesJob>() {
    override fun handleInTokenScope(job: RefreshBrandPreorderStatusesJob): JobRun {
        val isEnabled = transactor.callPrimaryReadOnly { session ->
            enabledPreorderSyncSettingFinder.findEnabledSetting(
                session = session,
                dbBrandLink = session.load(brandLinkScoping.brandLinkId),
            ) != null
        }
        if (!isEnabled) {
            return JobRun.skip("Preorder classification is not enabled for brand link ${job.brandLinkToken}")
        }

        var cursor: Cursor = Cursor.Start
        var publishedCount = 0
        while (cursor !is Cursor.End) {
            val page = transactor.callReplicaReadOnly { session -> getPosProductIdsPage(session, cursor) }
            jobPublisher.publishInBatch(
                page.posProductIds.map { posProductId ->
                    RefreshPosProductPreorderStatusJob(
                        brandLinkToken = job.brandLinkToken,
                        posProductId = posProductId,
                        pushDatesForPreordersAlreadyOnFaire = false,
                    )
                },
            )
            publishedCount += page.posProductIds.size
            cursor = page.cursor
        }
        val markedUnmatchedCount = markStaleClassifiedOptionsUnmatched()
        return JobRun.done(
            "Queued $publishedCount refreshes; marked $markedUnmatchedCount options unmatched (${job.brandLinkToken})",
        )
    }

    private fun markStaleClassifiedOptionsUnmatched(): Int {
        var nextMinIdExclusive: Id<DbPreorderSyncClassifiedProductOption>? = Id.of(0)
        var markedUnmatchedCount = 0
        while (nextMinIdExclusive != null) {
            val minIdExclusive = nextMinIdExclusive
            val page = transactor.callPrimary { session ->
                preorderClassifiedProductOptionPersistor.markStaleClassifiedOptionsUnmatchedPage(
                    session = session,
                    brandLinkId = brandLinkScoping.brandLinkId,
                    minIdExclusive = minIdExclusive,
                    batchSize = MARK_UNMATCHED_BATCH_SIZE,
                )
            }
            markedUnmatchedCount += page.markedUnmatchedCount
            nextMinIdExclusive = page.maxReadId
        }
        return markedUnmatchedCount
    }

    private fun getPosProductIdsPage(session: ReadSession, cursor: Cursor): QueryResults {
        return when (cursor) {
            Cursor.Start -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsFirstPage(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                minId = Id.of(0),
                batchSize = PAGE_SIZE,
            )
            is Cursor.NextPageCursor -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsNextPage(
                session = session,
                nextPageCursor = cursor,
            )
            Cursor.End -> throw IllegalStateException("cannot get page after Cursor.End")
        }
    }

    companion object {
        internal const val PAGE_SIZE = 100
        internal const val MARK_UNMATCHED_BATCH_SIZE = 500
    }
}
