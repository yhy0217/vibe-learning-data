package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.webhook.AbstractShopifyWebhookJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyWebhookSellingPlanGroupAddOrUpdateJobHandler @Inject internal constructor(
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val jobPublisher: JobPublisher,
) : AbstractShopifyWebhookJobHandler<ShopifyWebhookSellingPlanGroupAddOrUpdateJob>() {
    override fun handleForPosLink(job: ShopifyWebhookSellingPlanGroupAddOrUpdateJob): JobRun {
        if (linkScoping.posSource != SHOPIFY_SALES_CHANNEL_BRAND) return JobRun.skip("Not a Sales Channel brand")
        if (!productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(linkScoping.posLinkId)) {
            return JobRun.skip("Shopify selling plan replication is disabled")
        }

        val eventId = job.event.id ?: return JobRun.abort("Selling plan group webhook is missing id")
        jobPublisher.publish(
            ShopifySellingPlanGroupPullerJob(
                posLinkToken = linkScoping.posLinkToken,
                sellingPlanGroupExternalId = ExternalSellingPlanGroupId(eventId.toString()),
            ),
        )
        return JobRun.done()
    }
}
