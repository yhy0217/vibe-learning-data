package com.faire.unlisted_products.actions

import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.carts.proto.CartsServiceGetUnlistedProductsBlockingServer
import com.faire.carts.proto.GetUnlistedProductsRequest
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.carts.proto.UnlistedProducts
import com.faire.carts.v2.CartAuthChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.unlisted_products.UnlistedProductsService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class GetUnlistedProductsAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
    private val sessionDataProvider: SessionDataProvider,
    private val cartAuthChecker: CartAuthChecker,
) : WebAction, CartsServiceGetUnlistedProductsBlockingServer {

    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER])
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Get("/api/unlisted-products")
    fun getUnlistedProducts(
        @QueryParam("cart_token") cartToken: Token<CART>?,
        @QueryParam("brand_order_token") brandOrderToken: Token<BRAND_ORDER>?,
    ): GetUnlistedProductsResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        requireAuth(sessionData.isRetailer || sessionData.isBrand)

        validate(cartToken, brandOrderToken)

        if (cartToken != null) {
            cartAuthChecker.assertCartAccess(cartToken)
        }

        return unlistedProductsService.getUnlistedProducts(
            cartToken = cartToken,
            brandOrderToken = brandOrderToken,
            retailerToken = sessionData.retailerToken,
        ).toResponse()
    }

    @BackendAccess
    @LogRequest
    override fun GetUnlistedProducts(request: GetUnlistedProductsRequest): GetUnlistedProductsResponse {
        validate(request.cartToken?.toToken(), request.brandOrderToken?.toToken())

        return unlistedProductsService.getUnlistedProducts(
            cartToken = request.cartToken?.toToken(),
            brandOrderToken = request.brandOrderToken?.toToken(),
            retailerToken = request.retailerToken?.toToken(),
        ).toResponse()
    }

    private fun validate(cartToken: Token<CART>?, brandOrderToken: Token<BRAND_ORDER>?) {
        requireRequest(cartToken != null || brandOrderToken != null) {
            "either cart_token or brand_order_token must be in query param"
        }

        requireRequest(cartToken == null || brandOrderToken == null) {
            "both cart_token and brand_order_token cannot be in query param"
        }
    }

    private fun Map<Token<BRAND>, List<UnlistedProduct>>.toResponse(): GetUnlistedProductsResponse {
        return GetUnlistedProductsResponse(
            this.mapKeys { it.key.id }
                .mapValues { UnlistedProducts(it.value) },
        )
    }
}
