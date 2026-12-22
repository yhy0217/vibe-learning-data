package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.RejectMispricingIssueService
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.RejectMispricingIssueRequest
import com.faire.proto.data.product.pricing.RejectMispricingIssueResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class RejectMispricingIssueAction @Inject constructor(
    private val rejectMispricingIssueService: RejectMispricingIssueService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Post("/api/catalogs/products/price-issues/reject")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    @LogRequest
    fun rejectMispricingIssue(
        @RequestBody request: RejectMispricingIssueRequest,
    ): RejectMispricingIssueResponse {
        val session = sessionDataProvider.getOrThrow()
        val brandToken = session.brandToken ?: throw forbidden()

        if (request.productUniverseProductOptionPriceTokens.isEmpty()) {
            throw badRequest(message = "product_universe_product_option_price_tokens must not be empty")
        }

        val productUrlByToken = request.issueFeedbackEntries
            .filter { it.productUniverseProductOptionPriceToken != null && !it.productUrl.isNullOrBlank() }
            .associate { entry ->
                entry.productUniverseProductOptionPriceToken!!.toToken<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to
                    entry.productUrl!!
            }

        return rejectMispricingIssueService.reject(
            brandToken = brandToken,
            userToken = session.userToken,
            productUniverseProductOptionPriceTokens = request.productUniverseProductOptionPriceTokens.map {
                it.toToken<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
            },
            reasons = request.reasons,
            textReason = request.textReason,
            productUrlByToken = productUrlByToken,
        )
    }
}
