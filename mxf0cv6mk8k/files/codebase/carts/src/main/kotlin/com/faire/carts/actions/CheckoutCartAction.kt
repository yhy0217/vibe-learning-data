package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.proto.CartsServiceCheckoutCartBlockingServer
import com.faire.carts.proto.CheckoutCartRequest
import com.faire.carts.proto.CheckoutCartResponse
import com.faire.carts.v2.CartCheckoutProcessor
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class CheckoutCartAction @Inject constructor(
    private val cartCheckoutProcessor: CartCheckoutProcessor,
) : WebAction, CartsServiceCheckoutCartBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun CheckoutCart(request: CheckoutCartRequest): CheckoutCartResponse {
        val retailerCartToken = requireRequestNotNull(request.retailerCartToken) { "Retailer cart token must be non-null" }
        val orderCartToken = request.orderCartToken?.toToken<CART>()

        val checkoutCartToken = cartCheckoutProcessor.checkout(
            retailerCartToken = retailerCartToken.toToken(),
            orderCartToken = orderCartToken,
            brandTokens = request.brandTokens.map { it.toToken() },
            isForBrandInvoice = request.isForBrandInvoice ?: false,
            includeOnlySelectedItems = request.includeOnlySelectedItems ?: false,
            cartItemTokens = request.cartItemTokens.mapToSet { it.toToken() },
        )

        return CheckoutCartResponse(checkoutCartToken = checkoutCartToken.id)
    }
}
