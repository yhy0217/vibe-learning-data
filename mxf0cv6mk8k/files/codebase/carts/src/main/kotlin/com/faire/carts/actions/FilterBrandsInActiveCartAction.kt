package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DarkReads
import com.faire.api.Docs
import com.faire.carts.v2.CartBrandsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.FilterBrandsInActiveCartResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class FilterBrandsInActiveCartAction @Inject constructor(
    private val cartBrandsFetcher: CartBrandsFetcher,
) : WebAction {
    @EndpointPriority(Priority.LOW)
    @Get("/api/v2/carts/brands/in-cart")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DarkReads
    @MonitorLatency
    @Docs("Filters the provided brand tokens to the ones in the retailer's active cart")
    fun filterBrandsInActiveCart(
        @QueryParam("brand_tokens") brandTokens: List<Token<BRAND>>?,
    ): FilterBrandsInActiveCartResponse {
        if (brandTokens.isNullOrEmpty()) throw badRequest("Must provide at least one brand token")

        return FilterBrandsInActiveCartResponse(
            brandTokens = cartBrandsFetcher.filterBrandsInActiveCart(brandTokens).map { it.id },
        )
    }
}
