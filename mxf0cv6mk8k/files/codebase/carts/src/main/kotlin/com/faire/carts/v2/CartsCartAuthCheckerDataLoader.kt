package com.faire.carts.v2

import com.faire.api.ApiException
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbCartTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsCartAuthCheckerDataLoader @Inject internal constructor(
    private val transactor: Transactor,
) : CartAuthChecker.DataLoader {
    override fun loadCart(retailerToken: Token<RETAILER>?, cartToken: Token<CART>): CartWithStatusAndRetailerToken {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartTable) { carts ->
                addEq(carts.token, cartToken)

                project(
                    CartWithStatusAndRetailerTokenProjection.create(
                        token = carts.token,
                        active = carts.active,
                        retailerToken = carts.retailerToken,
                    ),
                )
            }.uniqueResult()
        } ?: throw ApiException.notFound(message = "Cart with token $cartToken not found")
    }

    override fun loadCartItem(retailerToken: Token<RETAILER>?, cartItemToken: Token<CART_ITEM>): CartWithStatusAndRetailerToken? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken)

                val carts = join(cartItems.cart)

                project(
                    CartWithStatusAndRetailerTokenProjection.create(
                        token = carts.token,
                        active = carts.active,
                        retailerToken = carts.retailerToken,
                    ),
                )
            }.uniqueResult()
        }
    }
}
