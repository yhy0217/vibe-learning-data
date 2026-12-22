package com.faire.carts.actions

import com.faire.api.ApiException
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.ItemCustomizationChargeRepricer
import com.faire.carts.proto.CartsServiceSetCartRetailerBlockingServer
import com.faire.carts.proto.SetCartRetailerRequest
import com.faire.carts.proto.SetCartRetailerResponse
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class SetCartRetailerAction @Inject constructor(
    private val transactor: Transactor,
    private val itemCustomizationChargeRepricer: ItemCustomizationChargeRepricer,
) : WebAction, CartsServiceSetCartRetailerBlockingServer {
    @BackendAccess
    @LogRequest
    override fun SetCartRetailer(request: SetCartRetailerRequest): SetCartRetailerResponse {
        val token = request.token ?: throw ApiException.badRequest("Missing token")
        val newRetailerToken = request.retailerToken?.toToken<RETAILER>()
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, token.toToken())
            val previousRetailerToken = dbCart.retailerToken
            dbCart.retailerToken = newRetailerToken
            for (dbBrandCart in dbCart.getBrandCarts()) {
                dbBrandCart.retailerToken = newRetailerToken
                session.update(dbBrandCart)
            }
            session.update(dbCart)
            if (newRetailerToken != null && newRetailerToken != previousRetailerToken) {
                itemCustomizationChargeRepricer.repriceForRetailer(session, dbCart, newRetailerToken)
            }
        }
        return SetCartRetailerResponse()
    }
}
