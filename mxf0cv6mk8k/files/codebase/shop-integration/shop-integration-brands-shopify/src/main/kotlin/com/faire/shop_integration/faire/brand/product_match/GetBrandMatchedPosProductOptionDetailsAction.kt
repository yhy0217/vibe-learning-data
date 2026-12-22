package com.faire.shop_integration.faire.brand.product_match

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.api.requireRequest
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandPosProductService
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandMatchedPosProductOptionDetailsAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandPosProductService: BrandPosProductService,
    @Named("getBrandMatchedPosProductOptionsMaxRequestSize")
    private val maxProductOptionsRequestSize: Int,
) : WebAction {
    /**
     * All the functionality should be in [handleRequest]
     */
    @Post("$API_BRAND_PATH/get-brand-matched-pos-product-option-details")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun getBrandMatchedPosProductOptions(
        @RequestBody request: GetBrandMatchedPosProductOptionDetailsRequest,
    ): GetBrandMatchedPosProductOptionDetailsResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(
        request: GetBrandMatchedPosProductOptionDetailsRequest,
    ): GetBrandMatchedPosProductOptionDetailsResponse {
        requireRequest(request.faireProductOptionTokens.size <= maxProductOptionsRequestSize) {
            "Too many product option tokens: ${request.faireProductOptionTokens.size}. Maximum allowed " +
                "is $maxProductOptionsRequestSize."
        }

        if (request.faireProductOptionTokens.isEmpty()) {
            return GetBrandMatchedPosProductOptionDetailsResponse()
        }

        return brandPosProductService.getBrandMatchedPosProductOptionDetails(
            brandLinkId = linkScoping.brandLinkId,
            productOptionTokens = request.faireProductOptionTokens.map { it.toToken<PRODUCT_OPTION>() },
        )
    }
}
