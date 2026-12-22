package com.faire.shop_integration.faire.brand.product_match

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.common.toToken
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandPosProductService
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class GetBrandMatchedPosProductOptionPriceCurrenciesAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandPosProductService: BrandPosProductService,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Deprecated(
        message = "This endpoint is deprecated in favour of a generic endpoint which is not specific to price sync",
        replaceWith = ReplaceWith("/$API_BRAND_PATH/get-brand-matched-pos-product-option-details"),
    )
    @Post("$API_BRAND_PATH/get-brand-matched-pos-product-option-price-currencies")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getBrandMatchedPosProductOptionPriceCurrencies(
        @RequestBody request: GetBrandMatchedPosProductOptionPriceCurrenciesRequest,
    ): GetBrandMatchedPosProductOptionPriceCurrenciesResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(
        request: GetBrandMatchedPosProductOptionPriceCurrenciesRequest,
    ): GetBrandMatchedPosProductOptionPriceCurrenciesResponse {
        return GetBrandMatchedPosProductOptionPriceCurrenciesResponse(
            matchedCurrencies = brandPosProductService.getProductOptionTokenToMatchedCurrencies(
                brandLinkId = linkScoping.brandLinkId,
                productOptionTokens = request.faireProductOptionTokens.map { it.toToken() },
            ).mapKeys { it.key.id },
        )
    }
}
