package com.faire.shipping.pallet_shipping.endpoint.brand_eligibility

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.pallet_shipping.service.brand_eligibility.PalletShippingBrandEligibilityAdminService
import com.faire.shipping.proto.PalletShippingBrandEligibilityAdminResponse
import com.faire.shipping.proto.UpdatePalletShippingBrandEligibilityOverrideRequest
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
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
@TagProductArea(ProductArea.SHIPPING)
@OpenForTesting
internal class PalletShippingBrandEligibilityAdminAction @Inject constructor(
    private val adminService: PalletShippingBrandEligibilityAdminService,
) : WebAction {

    @OperationalDoc(
        purpose = """
        Fetches whether the brand is eligible for pallet shipping, with the DS-provided value and any Admin override.
    """,
        failureImpact = """
            No user impact on failure. Admin view of the brand's pallet shipping eligibility will be degraded.
    """,
    )
    @Get("/api/v3/shipping/admin/pallet-shipping-eligibility")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @EndpointPriority(Priority.NORMAL)
    fun getPalletShippingBrandEligibility(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): PalletShippingBrandEligibilityAdminResponse {
        return adminService.get(brandToken)
    }

    @OperationalDoc(
        purpose = """
        Sets or clears the Admin override of a brand's pallet shipping eligibility.
    """,
        failureImpact = """
            No immediate CUJ user impact on failure. Admin cannot enable or disable a brand for pallet shipping
             until the endpoint recovers.
    """,
    )
    @Post("/api/v3/shipping/admin/pallet-shipping-eligibility")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @EndpointPriority(Priority.NORMAL)
    @EnableInputValidation
    @LogRequest
    fun updatePalletShippingBrandEligibilityOverride(
        @RequestBody request: UpdatePalletShippingBrandEligibilityOverrideRequest,
    ): PalletShippingBrandEligibilityAdminResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken is required" }.toToken<BRAND>()
        return adminService.setAdminOverride(brandToken, request.adminOverride)
    }
}
