package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueAppealService
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesRequest
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesResponse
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
internal class AppealAllMispricingIssuesAction @Inject constructor(
    private val mispricingIssueAppealService: MispricingIssueAppealService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Post("/api/catalogs/products/price-issues/appeal-all")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    @LogRequest
    fun appealAllMispricingIssues(
        @RequestBody request: AppealAllMispricingIssuesRequest,
    ): AppealAllMispricingIssuesResponse {
        val session = sessionDataProvider.getOrThrow()
        val brandToken = session.brandToken ?: throw forbidden()
        val userToken = session.userToken ?: throw SessionData.sessionException()

        val productUrlByToken = request.issueFeedbackEntries
            .filter { it.productUniverseProductOptionPriceToken != null && !it.productUrl.isNullOrBlank() }
            .associate { entry ->
                entry.productUniverseProductOptionPriceToken!!.toToken<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to
                    entry.productUrl!!
            }

        return mispricingIssueAppealService.appealAll(
            brandToken = brandToken,
            userToken = userToken,
            reasons = request.reasons,
            textReason = request.textReason,
            productUrlByToken = productUrlByToken,
        )
    }
}
