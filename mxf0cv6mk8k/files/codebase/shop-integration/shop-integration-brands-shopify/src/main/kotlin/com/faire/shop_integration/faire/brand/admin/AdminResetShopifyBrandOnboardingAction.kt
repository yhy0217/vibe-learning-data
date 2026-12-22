package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.ResetShopifyBrandOnboardingRequest
import com.faire.shop_integration.ResetShopifyBrandOnboardingResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResetShopifyBrandOnboardingAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val adminResetShopifyBrandOnboardingService: AdminResetShopifyBrandOnboardingService,
) : WebAction {

    @Post("${BRAND_ADMIN_URL_ROOT}/{brand_token}/reset-onboarding")
    @EndpointPriority(Priority.LOW)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    @LogRequest
    fun resetOnboarding(
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
        @RequestBody request: ResetShopifyBrandOnboardingRequest,
    ): ResetShopifyBrandOnboardingResponse {
        val reason = request.reason?.takeIf { it.isNotBlank() }
            ?: throw badRequest("reason is required")
        val reasonTicketUrl = request.reasonTicketUrl?.takeIf { it.isNotBlank() }
            ?: throw badRequest("reasonTicketUrl is required")

        return linkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            adminResetShopifyBrandOnboardingService.resetOnboarding(
                reason = reason,
                reasonTicketUrl = reasonTicketUrl,
            )

            ResetShopifyBrandOnboardingResponse()
        }
    }
}
