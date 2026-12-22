package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandOnboardingInformationResponse
import com.faire.shop_integration.faire.BrandFaireInternalClient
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

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetBrandOnboardingInformationAction @Inject constructor(
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val brandLinkScoping: BrandLinkScoping,
    private val wholesaleStorefrontAutoOpenResolver: WholesaleStorefrontAutoOpenResolver,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/brand-onboarding-information")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandOnboardingInformation(): GetBrandOnboardingInformationResponse {
        val brandToken = brandLinkScoping.faireBrandToken
        val onboardingInfo = brandFaireInternalClient.getBrandOnboardingInformation(brandToken)

        return GetBrandOnboardingInformationResponse(
            hasNonDeletedProducts = onboardingInfo.hasNonDeletedProducts,
            active = onboardingInfo.active,
            isShopPreviewed = onboardingInfo.isShopPreviewed,
            shouldAutoOpenWholesaleStorefront = wholesaleStorefrontAutoOpenResolver.shouldAutoOpenWholesaleStorefront(
                brandToken = brandToken,
                brandLinkId = brandLinkScoping.brandLinkIdOrNull(),
            ),
        )
    }
}
