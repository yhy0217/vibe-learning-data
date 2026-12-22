package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Action to complete a migration stage for product auto creation and status sync.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CompleteProductAutoCreationAndStatusSyncMigrationStageAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val migrationStageHelper: ProductAutoCreationAndStatusSyncMigrationStageHelper,
) : WebAction {
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/product-auto-create-and-status-sync-migration-stage")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun completeBrandProductAutoCreationAndStatusSyncMigrationStage(
        @RequestBody request: ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest,
    ): ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse {
        val stageToComplete = requireRequestNotNull(request.stageToComplete) {
            "The value for migration stage to complete must not be null."
        }

        return ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse(
            lastCompletedStage = migrationStageHelper.completeMigrationStage(
                brandLinkId = linkScoping.brandLinkId,
                migrationStageToComplete = stageToComplete,
                importProductsToFaireAs = request.importProductsToFaireAs,
            ),
        )
    }
}
