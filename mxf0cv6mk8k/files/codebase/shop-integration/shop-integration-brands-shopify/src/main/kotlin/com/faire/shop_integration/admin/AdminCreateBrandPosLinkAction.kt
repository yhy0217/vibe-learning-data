package com.faire.shop_integration.admin

import com.faire.api.ApiException
import com.faire.api.DoNotMarkAsUnused
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.EXTRA_LOW
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.AdminCreateBrandPosLinkRequest
import com.faire.shop_integration.AdminCreateBrandPosLinkResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Admin API to create brand POS links directly with OAuth credentials.
 *
 * This endpoint allows administrators to create POS links for brands
 * by providing OAuth credentials (access token, refresh token) and merchant information,
 * bypassing the standard OAuth flow.
 *
 * Use cases:
 * - Support scenarios requiring manual link creation
 * - Testing and development
 * - Data migration
 */
@Singleton
@TagProductArea(ProductArea.FAIRESYNC)
internal class AdminCreateBrandPosLinkAction @Inject constructor(
    private val env: Env,
    private val adminBrandPosLinkService: AdminBrandPosLinkService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Post("$BRAND_ADMIN_URL_ROOT/create-pos-link")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_RETAILERS_POS_DEBUGGING])
    @EndpointPriority(EXTRA_LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @DoNotLogRequest
    fun createPosLink(
        @RequestBody request: AdminCreateBrandPosLinkRequest,
    ): AdminCreateBrandPosLinkResponse {
        check(!env.isProduction) { "For security reasons, this action is not allowed in production" }

        // Validate required fields at API layer
        requireNotNull(request.brandToken) { "brandToken is required" }
        requireNotNull(request.posType) { "posType is required" }
        requireNotNull(request.merchantId) { "merchantId is required" }
        requireNotNull(request.accessToken) { "accessToken is required" }

        val userToken = sessionDataProvider.getOrThrow().userToken ?: throw ApiException.unauthorized()

        return adminBrandPosLinkService.createBrandPosLink(request, userToken)
    }
}
