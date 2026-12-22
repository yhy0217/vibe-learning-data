package com.faire.carts.actions

import com.faire.api.Docs
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.carts.CartsCartManager
import com.faire.carts.persistence.RetailerQueries
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.sumOrZeroOf
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest.AddToCartItem
import com.faire.proto.carts.ComputeExpectedAddToCartAmountResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class ComputeExpectedAddToCartAmountAction @Inject constructor(
    private val transactor: Transactor,
    private val cartManager: CartsCartManager,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/v2/carts/expected-add-to-cart-amount/compute")
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @Docs("compute the expected add to cart amount for retailers before they add items to their cart")
    @DoNotLogRequest
    fun computeExpectedAddToCartAmount(
        @RequestBody request: ComputeExpectedAddToCartAmountRequest,
    ): ComputeExpectedAddToCartAmountResponse {
        val retailerToken = sessionDataProvider.get()?.retailerToken

        requireRequestNotNull(retailerToken) {
            "Must be in a Retailer session"
        }
        validateRequest(request.addToCartItems)

        val (retailerCountry, retailerCurrency) = transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
            Pair(dbRetailer.country, dbRetailer.currencyUnit)
        }

        val addToCartItemWithPrices = cartManager.calculateAddToCartItemWithPrices(
            retailerCountry = retailerCountry,
            retailerCurrency = retailerCurrency,
            requestItems = request.addToCartItems,
        )

        return ComputeExpectedAddToCartAmountResponse(
            addToCartItemPrices = addToCartItemWithPrices.map { (item, totalItemPrice) ->
                ComputeExpectedAddToCartAmountResponse.AddToCartItemPrice(
                    addToCartItem = item,
                    totalItemPrice = totalItemPrice,
                )
            },
            totalAmount = addToCartItemWithPrices.values.sumOrZeroOf(retailerCurrency),
        )
    }

    private fun validateRequest(addToCartItems: List<AddToCartItem>) {
        requireRequest(addToCartItems.isNotEmpty()) {
            "At least one item must be provided in the request"
        }

        for (item in addToCartItems) {
            val quantity = item.quantity
            requireRequest(quantity != null && quantity >= 0) {
                "Quantity must be non-negative"
            }

            val productOptionToken = item.productOptionToken
            val productCollectionToken = item.productCollectionToken

            requireRequest(
                productOptionToken != null && productCollectionToken == null
                    || productOptionToken == null && productCollectionToken != null,
            ) {
                "Either productOptionToken or productCollectionToken must be provided, but not both"
            }
        }
    }
}
