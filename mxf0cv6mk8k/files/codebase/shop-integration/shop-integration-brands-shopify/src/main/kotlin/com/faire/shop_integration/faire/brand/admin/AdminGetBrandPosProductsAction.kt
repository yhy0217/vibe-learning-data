package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants
import com.faire.shop_integration.GetPosProductsResponse
import com.faire.shop_integration.IncludeLinkState
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val MAX_QUERY_SIZE = 100
private const val MIN_PAGE_SIZE = 1
private const val MAX_PAGE_SIZE = 300
private const val DEFAULT_PAGE_SIZE = 20
private const val DEFAULT_PAGE_NUMBER = 1

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminGetBrandPosProductsAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val adminBrandPosProductsService: AdminBrandPosProductsService,
) : WebAction {
    @Get("${AdminConstants.BRAND_ADMIN_URL_ROOT}/{brand_token}/pos-products")
    @EndpointPriority(Priority.LOW)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    fun getPosProducts(
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
        @QueryParam("query") query: String?,
        @QueryParam("page") page: Int?,
        @QueryParam("page_size") pageSize: Int?,
        @QueryParam("only_include_deleted") onlyIncludeDeleted: Boolean?,
        @QueryParam("include_link_state") includeLinkState: IncludeLinkState?,
    ): GetPosProductsResponse {
        return linkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            adminBrandPosProductsService.getPosProductsPaginated(
                query = query?.take(MAX_QUERY_SIZE),
                oneBasedPageNumber = page?.coerceAtLeast(DEFAULT_PAGE_NUMBER) ?: DEFAULT_PAGE_NUMBER,
                pageSize = pageSize?.coerceIn(MIN_PAGE_SIZE, MAX_PAGE_SIZE) ?: DEFAULT_PAGE_SIZE,
                onlyIncludeDeleted = onlyIncludeDeleted ?: false,
                includeLinkState = includeLinkState ?: IncludeLinkState.ANY,
            )
        }
    }
}
