package com.faire.shop_integration.syncpos.events

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderMatchChangedEventJob
import com.faire.shop_integration.faire.brand.sync.brandorder.ReconcileBrandOrderShippingCostJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class FaireBrandOrderMatchChangedEventJobHandler @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireBrandOrderMatchChangedEventJob>() {
    override fun handleInTokenScope(job: FaireBrandOrderMatchChangedEventJob): JobRun {
        if (brandLinkScoping.posType == RetailerPosType.SHOPIFY) {
            if (settings.get(brandLinkScoping.faireBrandToken, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)) {
                jobPublisher.publish(ReconcileBrandOrderShippingCostJob(brandLinkScoping.brandLinkToken, job.brandOrderMatchId))
            }
            jobPublisher.publish(PushSingleShopifyBrandOrderJob(brandLinkScoping.brandLinkToken, job.brandOrderMatchId))
            return JobRun.done()
        }
        return JobRun.skip()
    }
}
