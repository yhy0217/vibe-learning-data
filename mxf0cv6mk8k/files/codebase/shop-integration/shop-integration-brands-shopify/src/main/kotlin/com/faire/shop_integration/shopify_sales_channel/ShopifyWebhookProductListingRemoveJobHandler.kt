package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.faire.brand.product_match.FaireProductUnlister
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.shopify.ShopifyProductDeleter
import com.faire.shop_integration.syncpos.shopify.ShopifyProductDeleter.DeleteType
import com.faire.shop_integration.syncpos.shopify.webhook.AbstractShopifyWebhookJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingRemoveJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyWebhookProductListingRemoveJobHandler @Inject internal constructor(
    private val shopifyProductDeleter: ShopifyProductDeleter,
    private val faireProductUnlister: FaireProductUnlister,
) : AbstractShopifyWebhookJobHandler<ShopifyWebhookProductListingRemoveJob>() {
    override fun handleForPosLink(job: ShopifyWebhookProductListingRemoveJob): JobRun {
        val posSource = linkScoping.posSource
        val posLinkId = linkScoping.posLinkId
        val posLinkToken = linkScoping.posLinkToken
        if (posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
            return JobRun.skip("Skip for non SHOPIFY_SALES_CHANNEL_BRAND")
        }

        val externalId = job.event.productListing?.productId?.toString() ?: run {
            logger.error { "product_listings/remove webhook did not contain a product_id for merchant ${job.merchantId}" }
            return JobRun.skip("Missing product ID")
        }

        // We need to look for matches before deleting Shopify products or else the matches become UNMATCHED
        val unlistTargets = faireProductUnlister.resolveForUnlistedPosProduct(
            posLinkToken = posLinkToken,
            posProductExternalId = externalId,
        )

        logger.filteredInfo(posLinkToken) { "soft delete pos product with external ID $externalId" }
        shopifyProductDeleter.deleteShopifyProductById(
            posLinkId = posLinkId,
            posLinkToken = posLinkToken,
            shopifyProductIdToDelete = externalId,
            deleteType = DeleteType.UNPUBLISHED_FROM_SALES_CHANNEL,
        )

        faireProductUnlister.publishUnlistJobs(unlistTargets)

        return JobRun.done()
    }
}
