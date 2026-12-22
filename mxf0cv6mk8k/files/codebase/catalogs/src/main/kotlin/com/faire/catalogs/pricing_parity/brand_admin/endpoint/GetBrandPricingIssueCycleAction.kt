package com.faire.catalogs.pricing_parity.brand_admin.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.brand_admin.service.GetBrandPricingIssueCycleService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.admin.GetBrandPricingIssueCycleResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetBrandPricingIssueCycleAction @Inject constructor(
    private val getBrandPricingIssueCycleService: GetBrandPricingIssueCycleService,
) : WebAction {
    @Get("/api/catalogs/admin/pricing-parity/{brand_token}/cycles/{cycle_token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun getBrandPricingIssueCycle(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("cycle_token") cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    ): GetBrandPricingIssueCycleResponse = getBrandPricingIssueCycleService.get(brandToken, cycleToken)
}
