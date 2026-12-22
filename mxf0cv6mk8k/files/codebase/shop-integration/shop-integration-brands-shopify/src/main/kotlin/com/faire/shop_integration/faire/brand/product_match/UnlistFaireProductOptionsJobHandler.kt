package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class UnlistFaireProductOptionsJobHandler @Inject internal constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) : JobHandler<UnlistFaireProductOptionsJob> {
    override fun handle(job: UnlistFaireProductOptionsJob): JobRun {
        val productToken = job.identifierToken
        if (job.productOptionTokens.isEmpty()) {
            return JobRun.skip("No product options to unlist for product ${productToken.id}")
        }

        catalogsServiceClient.discontinueProductOptionsAsync(
            brandToken = job.brandToken,
            productToken = productToken,
            options = job.productOptionTokens,
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        FaireProductOptionsUnlistedMetric.record(job.productOptionTokens.size)
        logger.info(
            "Unlisting Faire product options that were deleted on the POS",
            mapOf(
                "brandToken" to job.brandToken.id,
                "productToken" to productToken.id,
                "productOptionCount" to job.productOptionTokens.size,
                "productOptionTokens" to job.productOptionTokens.map { it.id },
            ),
        )

        return JobRun.done()
    }
}
