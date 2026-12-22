package com.faire.carts

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.persistence.AddressQueries
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.producers.CartSummaryProducerGraph
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.LoadStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.CART)
internal class GetCartSummaryService @Inject constructor(
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val cartSummaryProducerGraph: CartSummaryProducerGraph,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val transactor: Transactor,
) {
    fun getCartSummary(
        brandTokens: List<Token<BRAND>>,
        isSideCart: Boolean,
        isFaireSourceCart: Boolean,
        includeOnlySelectedItems: Boolean,
        loadStrategy: LoadStrategy?,
        shippingAddressToken: Token<ADDRESS>? = null,
    ): CartSummaryResponseV2 {
        val retailer = actionScopedCartRetailer.get()
        val cartToken = retailer.cartToken ?: throw notFound(message = "No cart found for ${retailer.token}")
        val validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
            cartToken = cartToken,
            brandTokens = brandTokens.toSet(),
            retailerToken = retailer.token,
            isSideCart = isSideCart,
        )
        if (shippingAddressToken != null && !ownsShippingAddress(retailer, shippingAddressToken)) {
            throw ApiException.notFound(entityToken = shippingAddressToken)
        }

        return cartSummaryProducerGraph.produce(
            cartRetailer = retailer,
            validatedGetCartRequest = validatedGetCartRequest,
            cartToken = cartToken,
            isSideCart = isSideCart,
            requestedBrandTokens = brandTokens,
            isFaireSourceCart = isFaireSourceCart,
            includeOnlySelectedItems = includeOnlySelectedItems,
            loadStrategy = loadStrategy,
            estimateShipping = true,
            shippingAddressToken = shippingAddressToken,
            instrumentLinkToken = null,
            promoCodes = listOf(),
            brandsByToken = mapOf(),
        ).toCartSummaryResponseV2()
    }

    private fun ownsShippingAddress(retailer: CartRetailer, shippingAddressToken: Token<ADDRESS>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            AddressQueries.findRetailerShippingAddress(
                session = session,
                dbRetailer = RetailerQueries.findByToken(session, retailer.token),
                addressToken = shippingAddressToken,
            )
        } != null
    }
}
