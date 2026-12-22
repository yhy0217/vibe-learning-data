package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.GetFulfillmentSyncSettingsResponse
import com.faire.shipping.proto.UpdateFulfillmentSyncSettingsRequest
import com.faire.shipping.proto.UpdateFulfillmentSyncSettingsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncSettingsAdminAction @Inject constructor(
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) : WebAction {

    @Get("/api/v3/shipping/admin/fulfillment/sync-settings")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.NORMAL)
    fun getSyncSettings(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): GetFulfillmentSyncSettingsResponse {
        // For now we only support one fulfillment vendor (ShipBob), but we can add a query param for vendor in the future
        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        return GetFulfillmentSyncSettingsResponse(settings = settings)
    }

    @Post("/api/v3/shipping/admin/fulfillment/sync-settings")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    fun updateSyncSettings(
        @RequestBody request: UpdateFulfillmentSyncSettingsRequest,
    ): UpdateFulfillmentSyncSettingsResponse {
        validateUpdateRequest(request)

        // For now we only support one fulfillment vendor (ShipBob), but we can add a field for vendor in the future.
        val brandToken = request.settings.first().brandToken!!.toToken<BRAND>()
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = request.settings.associate { it.configType!! to it.enabled!! },
        )

        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        return UpdateFulfillmentSyncSettingsResponse(settings = settings)
    }

    private fun validateUpdateRequest(request: UpdateFulfillmentSyncSettingsRequest) {
        requireRequest(request.settings.isNotEmpty()) { "settings must not be empty" }
        for (setting in request.settings) {
            requireRequestNotNull(setting.brandToken) { "brandToken is required" }
            requireRequest(setting.brandToken.isValidTokenOf(BRAND)) { "brandToken must be a valid brand token" }
            requireRequestNotNull(setting.configType) { "configType is required" }
            requireRequestNotNull(setting.enabled) { "enabled is required" }
        }
        requireRequest(request.settings.mapTo(mutableSetOf()) { it.brandToken }.size == 1) {
            "All settings must target a single brand"
        }
    }
}
