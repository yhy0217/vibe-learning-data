package com.faire.shop_integration.faire.brand.sync.price

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkSettingsCRUDService
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class GetBrandSourceOfTruthPriceAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandLinkSettingsCRUDService: BrandLinkSettingsCRUDService,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/source-of-truth-price")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getBrandSourceOfTruth(): GetBrandSourceOfTruthPriceResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(): GetBrandSourceOfTruthPriceResponse {
        return GetBrandSourceOfTruthPriceResponse(
            sourceOfTruthPrice = brandLinkSettingsCRUDService.getBrandSourceOfTruthPrice(linkScoping.brandLinkId),
        )
    }
}
