package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class RunAutomaticSkuMatcherJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
@Singleton
internal class RunAutomaticSkuMatcherJobHandler @Inject internal constructor(
    private val productOptionMatcher: BrandProductOptionMatcher,
    private val brandLinkScoping: BrandLinkScoping,
    private val clock: Clock,
    private val transactor: Transactor,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, RunAutomaticSkuMatcherJob>() {
    override fun handleInTokenScope(job: RunAutomaticSkuMatcherJob): JobRun {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            dbBrandLink.lastProductMatchingJobStartedAt = clock.currentInstant()
            dbBrandLink.lastProductMatchingJobCompletedAt = null
            session.update(dbBrandLink)
        }

        productOptionMatcher.runAutomaticSkuMatcher(brandLinkScoping.brandLinkId)

        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            dbBrandLink.lastProductMatchingJobCompletedAt = clock.currentInstant()
            session.update(dbBrandLink)
        }

        return JobRun.done()
    }
}
