package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetProductAutoCreationAndStatusSyncReleaseStatusAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) : WebAction {
    @Get("$API_BRAND_PATH/product-auto-creation-and-status-sync-release-status")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal():
        GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return handleRequest()
    }

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/product-auto-creation-and-status-sync-release-status")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandAutoCreationAndStatusSyncReleaseStatus(): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return handleRequest()
    }

    private fun handleRequest(): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        val releaseStatusInfo = productAutoCreationAndStatusSyncReleaseHelper.getReleaseStatusInfo(linkScoping.faireBrandToken)
        return GetBrandAutoCreationAndStatusSyncReleaseStatusResponse(
            isReleased = releaseStatusInfo.isReleased,
            releaseStatusBucket = releaseStatusInfo.bucket,
            lowRiskExistingIntegrationsMigrationFlow =
            productAutoCreationAndStatusSyncReleaseHelper.getLowRiskExistingIntegrationMigrationFlow(
                releaseStatusBucket = releaseStatusInfo.bucket,
            ),
            requiresPostForceMigrationTasks = releaseStatusInfo.requiresPostForceMigrationTasks,
        )
    }
}
