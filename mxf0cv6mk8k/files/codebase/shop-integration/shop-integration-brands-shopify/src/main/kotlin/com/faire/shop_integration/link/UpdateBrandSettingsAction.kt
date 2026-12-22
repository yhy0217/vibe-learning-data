package com.faire.shop_integration.link

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.ImportQuantityLimits
import com.faire.shop_integration.link.brand.BrandLinkSettingsCRUDService
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingsValidator
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class UpdateBrandSettingsAction @Inject constructor(
    private val brandLinkSettingsCRUDService: BrandLinkSettingsCRUDService,
    private val linkScoping: BrandLinkScoping,
    private val preorderSyncSettingsValidator: PreorderSyncSettingsValidator,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleBrandRequest]
     */
    @Post("$API_BRAND_PATH/settings")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun updateBrandSettings(
        @RequestBody request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosUpdateBrandSettingsResponse {
        return handleRequest(request)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/settings")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun updateBrandSettingsForShopifySalesChannel(
        @RequestBody request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosUpdateBrandSettingsResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(
        request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosUpdateBrandSettingsResponse {
        val newSettings = request.settings!!
        val invalidTags = newSettings.order_tags.filter { it.contains(',') }
        if (invalidTags.isNotEmpty()) {
            val invalidTagsString = invalidTags.joinToString { "\"$it\"" }
            throw BadRequestException("Invalid order_tags: [$invalidTagsString]. Must not contain comma")
        }

        if (newSettings.defaultCaseSize != null && newSettings.defaultCaseSize!! <= 0) {
            throw BadRequestException("Case size must be greater than 0.")
        }

        val defaultMinOrderQuantity = newSettings.defaultMinOrderQuantity
        if (defaultMinOrderQuantity != null && defaultMinOrderQuantity !in 1..ImportQuantityLimits.MAX_UNITS) {
            throw BadRequestException(
                "Minimum order quantity must be between 1 and ${ImportQuantityLimits.MAX_UNITS}.",
            )
        }

        if (newSettings.inventorySyncLocations.any { it.id == null }) {
            throw BadRequestException("Location Id cannot be empty.")
        }

        if (newSettings.inventory_sync != false &&
            newSettings.inventorySyncMode == PosLocationInventorySyncMode.SELECTED_LOCATIONS &&
            newSettings.inventorySyncLocations.isEmpty()
        ) {
            throw BadRequestException("Must select at least one location")
        }

        if (newSettings.untrackedInventoryHandling ==
            RetailerPosBrandLinkSettings.UntrackedInventoryHandling.UNTRACKED_INVENTORY_HANDLING_UNKNOWN
        ) {
            throw BadRequestException("untrackedInventoryHandling cannot be UNTRACKED_INVENTORY_HANDLING_UNKNOWN")
        }

        val newPreorderSyncSettings = newSettings.preorderSyncSettings
        if (newPreorderSyncSettings != null) {
            preorderSyncSettingsValidator.validate(linkScoping.faireBrandToken, newPreorderSyncSettings)
        }

        return RetailerPosUpdateBrandSettingsResponse(
            brandLinkSettingsCRUDService.updateBrandSettings(
                newSettings = newSettings,
                brandLinkId = linkScoping.brandLinkId,
                pushAllPrices = request.repushAllPrices ?: false,
            ),
        )
    }
}
