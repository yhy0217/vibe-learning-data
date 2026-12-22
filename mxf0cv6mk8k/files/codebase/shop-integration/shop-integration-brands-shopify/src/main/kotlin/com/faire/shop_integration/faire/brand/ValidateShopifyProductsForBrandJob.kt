package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.ValidateShopifyDbPosProductsJob
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ValidateShopifyProductsForBrandJob(
    override val identifierToken: Token<BRAND>,
) : TokenContextJob<BRAND>

/**
 * This job/handler triggers another job to revalidate all Shopify products for a particular brand.
 * We need to do this when a brand's shop currency is updated since it may change the status of the product validation.
 *
 * We have this additional layer of indirection because this job is published from a [DbFaireBrand] entity listener,
 * which does not know about the POS link for the brand. To avoid queries in the event listener we publish this job and
 * delegate the logic of going from brand to brand link to POS link.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class ValidateShopifyProductsForBrandJobHandler @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : TokenScopedJobHandler<BRAND, ValidateShopifyProductsForBrandJob>() {
    override fun handleInTokenScope(job: ValidateShopifyProductsForBrandJob): JobRun {
        val brandToken = job.identifierToken
        return transactor.callReplicaReadOnly { session ->
            val dbShopifyBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callReplicaReadOnly JobRun.skip("No active Shopify link found for brand $brandToken")
            jobPublisher.publish(ValidateShopifyDbPosProductsJob(dbShopifyBrandLink.pos_link.token))
            JobRun.done()
        }
    }
}
