package com.faire.shipping.shipping_profile.endpoint.ddp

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
import com.faire.shipping.proto.GetBrandDdpWhitelistResponse
import com.faire.shipping.proto.UpdateBrandDdpWhitelistRequest
import com.faire.shipping.proto.UpdateBrandDdpWhitelistResponse
import com.faire.shipping.shipping_profile.ddp.BrandDdpWhitelistService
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
internal class BrandDdpWhitelistAdminAction @Inject internal constructor(
    private val brandDdpWhitelistService: BrandDdpWhitelistService,
) : WebAction {

    @OperationalDoc(
        purpose = """
        Fetches whether the brand is permitted to ship with DDP shipment terms.
    """,
        failureImpact = """
            No user impact on failure. Admin view of the brand's shipping configuration will be
             degraded while their DDP status cannot be fetched.
    """,
    )
    @Get("/api/v3/shipping/admin/ddp-whitelist")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @EndpointPriority(Priority.NORMAL)
    fun getBrandDdpWhitelist(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): GetBrandDdpWhitelistResponse {
        return GetBrandDdpWhitelistResponse(
            ddpWhitelisted = brandDdpWhitelistService.getDdpWhitelisted(brandToken),
        )
    }

    @OperationalDoc(
        purpose = """
        Updates whether the brand is permitted to ship with DDP shipment terms.
    """,
        failureImpact = """
            No immediate CUJ user impact on failure. Admin will not be able to opt brands in to the DDP program,
             so fulfillment experience may be degraded while the brand cannot start shipping orders as DDP.
    """,
    )
    @Post("/api/v3/shipping/admin/ddp-whitelist")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    fun updateBrandDdpWhitelist(
        @RequestBody request: UpdateBrandDdpWhitelistRequest,
    ): UpdateBrandDdpWhitelistResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken is required" }.toToken<BRAND>()
        val ddpWhitelisted = requireRequestNotNull(request.ddpWhitelisted) { "ddpWhitelisted is required" }
        brandDdpWhitelistService.setDdpWhitelisted(brandToken, ddpWhitelisted)

        return UpdateBrandDdpWhitelistResponse()
    }
}
