package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.BrandOrderMatchConverter
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ConvertMatchedBrandOrdersJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val matchedFaireProductOptionTokens: List<Token<PRODUCT_OPTION>>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class ConvertMatchedBrandOrdersJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandOrderMatchConverter: BrandOrderMatchConverter,
    private val brandLinkScoping: BrandLinkScoping,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, ConvertMatchedBrandOrdersJob>() {
    override fun handleInTokenScope(job: ConvertMatchedBrandOrdersJob): JobRun {
        val brandLinkId = brandLinkScoping.brandLinkId

        transactor.callPrimary { session ->
            val unsyncedOrderMatches = FaireBrandOrderMatchQueries.findUnsyncedMatchesByFaireOptionTokens(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionTokens = job.matchedFaireProductOptionTokens,
            )

            for (unsyncedOrderMatch in unsyncedOrderMatches) {
                brandOrderMatchConverter.convertBrandOrderMatch(
                    session = session,
                    dbOrderMatch = unsyncedOrderMatch,
                    brandLinkId = brandLinkId,
                )
            }
        }

        return JobRun.done()
    }
}
