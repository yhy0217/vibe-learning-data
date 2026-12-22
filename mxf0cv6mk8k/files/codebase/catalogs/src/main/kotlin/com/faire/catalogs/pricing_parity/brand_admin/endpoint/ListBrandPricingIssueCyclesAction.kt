package com.faire.catalogs.pricing_parity.brand_admin.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.brand_admin.service.ListBrandPricingIssueCyclesService
import com.faire.catalogs.pricing_parity.brand_admin.service.toPricingProgramOrNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.admin.ListBrandPricingIssueCyclesResponse
import com.faire.proto.pricing_parity.admin.PricingProgramEnum
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_SIZE = 20
private const val MAX_PAGE_SIZE = 50
private const val DEFAULT_PAGE_NUMBER = 1

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListBrandPricingIssueCyclesAction @Inject constructor(
    private val listBrandPricingIssueCyclesService: ListBrandPricingIssueCyclesService,
) : WebAction {
    @Get("/api/catalogs/admin/pricing-parity/{brand_token}/cycles")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun listBrandPricingIssueCycles(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @QueryParam("program") programs: List<@JvmSuppressWildcards PricingProgramEnum.PricingProgram>?,
        @QueryParam("page") pageNumber: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): ListBrandPricingIssueCyclesResponse = listBrandPricingIssueCyclesService.list(
        brandToken = brandToken,
        programs = programs?.takeIf { it.isNotEmpty() }?.mapNotNullToSet { it.toPricingProgramOrNull() },
        pageNumber = if (pageNumber != null && pageNumber > 0) pageNumber else DEFAULT_PAGE_NUMBER,
        pageSize = if (pageSize != null && pageSize > 0) pageSize.coerceAtMost(MAX_PAGE_SIZE) else DEFAULT_PAGE_SIZE,
    )
}
