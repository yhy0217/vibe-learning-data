package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class UnlistFaireProductJobHandler @Inject internal constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) : JobHandler<UnlistFaireProductJob> {
    override fun handle(job: UnlistFaireProductJob): JobRun {
        val productToken = job.identifierToken

        try {
            val request = InternalUnpublishProductRequest(productToken = productToken.id)
            catalogsServiceClient.internalUnpublishProduct(request)
        } catch (e: ApiFailureException) {
            if (e.failure.reason == ApiFailureReason.BAD_REQUEST && e.failure.message != null) {
                when {
                    e.failure.message!!.contains("SOFT_DELETED") -> {
                        return JobRun.skip("Product ${productToken.id} is deleted on Faire")
                    }
                    e.failure.message!!.contains("Product is in the published collections") -> {
                        return JobRun.skip(
                            message = "Known limitation (FD-177265): we do not unpublish a product on Faire if it is the " +
                                "last product of a Faire Product Collection",
                        )
                    }
                }
            }
            logger.logFailure(e) { "Failed to unpublish product on Faire [Token<PRODUCT> = $productToken]" }
            return JobRun.retry("Failed to unpublish product on Faire [Token<PRODUCT> = $productToken]")
        }

        return JobRun.done()
    }
}
