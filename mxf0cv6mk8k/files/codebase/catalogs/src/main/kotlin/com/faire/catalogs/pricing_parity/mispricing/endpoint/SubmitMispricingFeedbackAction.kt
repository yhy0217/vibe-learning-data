package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.ListMispricingIssuesService
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackResponse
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

private const val PRODUCT_URL_MAX_CHARS = 2048

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SubmitMispricingFeedbackAction @Inject constructor(
    private val listMispricingIssuesService: ListMispricingIssuesService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/brand/products/price-issues/feedback")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    @DoNotLogRequest
    fun submitMispricingFeedback(
        @RequestBody request: SubmitMispricingFeedbackRequest,
    ): SubmitMispricingFeedbackResponse {
        val session = sessionDataProvider.getOrThrow()
        val brandToken = session.brandOrEditAsBrandToken ?: throw SessionData.sessionException()
        val userToken = session.userToken ?: throw SessionData.sessionException()

        val productUrl = request.productUrl
        if (productUrl != null && productUrl.length > PRODUCT_URL_MAX_CHARS) {
            throw badRequest(
                message = "productUrl must be at most $PRODUCT_URL_MAX_CHARS characters",
                fieldName = "productUrl",
            )
        }

        return listMispricingIssuesService.submitMispricingFeedback(
            brandToken = brandToken,
            userToken = userToken,
            reasons = request.reasons,
            textReason = request.textReason,
            productUrl = request.productUrl,
            productUniverseProductOptionPriceTokens = request.productUniverseProductOptionPriceTokens.map {
                it.toToken()
            },
        )
    }
}
