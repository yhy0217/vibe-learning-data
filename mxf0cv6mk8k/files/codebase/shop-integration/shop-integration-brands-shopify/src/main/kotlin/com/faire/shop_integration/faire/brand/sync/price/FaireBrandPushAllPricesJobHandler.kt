package com.faire.shop_integration.faire.brand.sync.price

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * This job is published in a few different scenarios when price sync settings are updated and the brand wants
 * to push all prices to Faire to reflect the new settings.
 *
 * With the Shopify price sync adoption project, we give the user the option to re-sync all prices with either
 * - the preserved margin on Faire for products with updated non-source of truth prices on Faire, or
 * - the margin set in the price conversion settings in Shopify sales channel.
 */
internal data class FaireBrandPushAllPricesJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val pushPricesOnlyIfPriceSyncIsOn: Boolean = true,

    /**
     * The margin to preserve on Faire. When null, no margin is preserved and all prices on Faire are updated with the
     * currently configured margin.
     */
    val marginToPreserveOnFaire: PriceConversionSetting? = null,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@Suppress("UnusedPrivateMember")
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@Singleton
internal class FaireBrandPushAllPricesJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    @Named("faireProductPushAllPricesBatchSize") private val faireProductPushAllPricesBatchSize: Int,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireBrandPushAllPricesJob>() {

    override fun handleInTokenScope(job: FaireBrandPushAllPricesJob): JobRun {
        val pushPrices = transactor.callReplicaReadOnly { session ->
            session.load(brandLinkScoping.brandLinkId).pushPrices
        }

        if (job.pushPricesOnlyIfPriceSyncIsOn && !pushPrices) {
            return JobRun.abort("Job was enqueued but push prices setting is off")
        }

        // Accumulate all option match IDs by product ID across all pages
        val allOptionMatchIdsByProductId =
            mutableMapOf<Id<DbFaireBrandProduct>, MutableSet<Id<DbBrandProductOptionMatch>>>()

        var cursor: Cursor = Cursor.Start
        while (cursor !is Cursor.End) {
            val abort = transactor.callReplicaReadOnly { session ->
                if (job.pushPricesOnlyIfPriceSyncIsOn && !session.load(brandLinkScoping.brandLinkId).pushPrices) {
                    return@callReplicaReadOnly true
                }

                val page = getPage(session, cursor)
                cursor = page.cursor

                // Accumulate option match IDs for each product
                for ((productId, optionMatchIds) in page.optionMatchIdsByProductId) {
                    allOptionMatchIdsByProductId.getOrPut(productId) { mutableSetOf() }.addAll(optionMatchIds)
                }

                return@callReplicaReadOnly false
            }
            if (abort) {
                return JobRun.abort("Price sync was disabled mid-job! Aborting!")
            }
        }

        // Publish one job per Faire product with all accumulated option match IDs
        val jobs = allOptionMatchIdsByProductId.map { (productId, optionMatchIds) ->
            FaireBrandPricePusherJob(
                identifierToken = brandLinkScoping.brandLinkToken,
                faireProductId = productId,
                optionMatchIds = optionMatchIds,
                preserveMarginOnFaire = job.marginToPreserveOnFaire != null,
                marginToPreserveOnFaire = job.marginToPreserveOnFaire,
                pushPricesOnlyIfPriceSyncIsOn = job.pushPricesOnlyIfPriceSyncIsOn,
            )
        }

        jobPublisher.publishInBatch(jobs)

        return JobRun.done()
    }

    private fun getPage(session: ReadSession, cursor: Cursor): QueryResults {
        return when (cursor) {
            Cursor.Start -> FaireBrandPricePushQueries.getPaginatingProductIdsWithMatchedOptionsFirstPage(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                minMatchId = Id.of(0),
                batchSize = faireProductPushAllPricesBatchSize,
            )

            is Cursor.NextPageCursor -> FaireBrandPricePushQueries.getPaginatingProductIdsWithMatchedOptionsNextPage(
                session = session,
                nextPageCursor = cursor,
            )

            Cursor.End -> throw IllegalStateException("cannot get page after Cursor.End")
        }
    }
}
