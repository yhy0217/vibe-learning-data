package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetProductAutoCreationAndStatusSyncMigrationStageResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Action to get the last completed migration stage for product auto creation and status sync.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetProductAutoCreationAndStatusSyncMigrationStageAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val migrationStageHelper: ProductAutoCreationAndStatusSyncMigrationStageHelper,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/product-auto-create-and-status-sync-migration-stage")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandProductAutoCreationAndStatusSyncMigrationStage():
        GetProductAutoCreationAndStatusSyncMigrationStageResponse {
        return GetProductAutoCreationAndStatusSyncMigrationStageResponse(
            lastCompletedStage = migrationStageHelper.getLastCompletedMigrationStage(
                brandLinkId = linkScoping.brandLinkId,
            ),
        )
    }
}
