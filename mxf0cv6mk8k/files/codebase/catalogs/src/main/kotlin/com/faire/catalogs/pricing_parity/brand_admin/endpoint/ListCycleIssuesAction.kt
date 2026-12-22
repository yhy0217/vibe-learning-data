package com.faire.catalogs.pricing_parity.brand_admin.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.brand_admin.service.ListCycleIssuesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum
import com.faire.proto.pricing_parity.admin.ListCycleIssuesResponse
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
internal class ListCycleIssuesAction @Inject constructor(
    private val listCycleIssuesService: ListCycleIssuesService,
) : WebAction {
    @Get("/api/catalogs/admin/pricing-parity/{brand_token}/cycles/{cycle_token}/issues")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun listCycleIssues(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("cycle_token") cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        @QueryParam("status") statuses: List<@JvmSuppressWildcards CycleIssueStatusEnum.CycleIssueStatus>?,
        @QueryParam("page") pageNumber: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): ListCycleIssuesResponse = listCycleIssuesService.list(
        brandToken = brandToken,
        cycleToken = cycleToken,
        statuses = statuses.orEmpty().toSet(),
        pageNumber = if (pageNumber != null && pageNumber > 0) pageNumber else DEFAULT_PAGE_NUMBER,
        pageSize = if (pageSize != null && pageSize > 0) pageSize.coerceAtMost(MAX_PAGE_SIZE) else DEFAULT_PAGE_SIZE,
    )
}
