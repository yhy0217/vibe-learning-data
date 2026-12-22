package com.faire.carts

import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartBasicInfoService @Inject constructor(
    private val transactor: Transactor,
) {
    fun getCartBasicInfo(cartToken: Token<CART>): CartBasicInfo {
        return transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            val requestedShipDates = BrandCartQueries.getRequestedShipDatesByBrandToken(session, dbCart.token)
            CartBasicInfo(
                token = dbCart.token,
                active = dbCart.active,
                requestedShipDates = requestedShipDates,
                retailerToken = dbCart.retailerToken,
                isForPurchaseOrder = dbCart.isForPurchaseOrder,
                version = dbCart.version,
            )
        }
    }
}
