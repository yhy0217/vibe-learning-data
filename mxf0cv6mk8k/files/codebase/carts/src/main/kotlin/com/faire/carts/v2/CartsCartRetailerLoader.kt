package com.faire.carts.v2

import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.persistence.DbRetailerFlattenedTable
import com.faire.carts.persistence.RetailerQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.asReadOnly
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartsCartRetailerLoader @Inject constructor(
    private val transactor: Transactor,
) : CartRetailerLoader {
    override fun loadCartRetailerForCart(session: ReadSession, cartToken: Token<CART>): CartRetailer {
        val cart = session.createYawnProjectedCriteria(DbCartTable) { carts ->
            addEq(carts.token, cartToken)

            project(
                CartWithStatusAndRetailerTokenProjection.create(
                    token = carts.token,
                    active = carts.active,
                    retailerToken = carts.retailerToken,
                ),
            )
        }.uniqueResult()

        val retailerToken = cart?.retailerToken ?: throw notFound(message = "Cart $cartToken not found")
        if (!cart.active) {
            throw CartServiceException(
                type = CartServiceException.Type.INACTIVE_CART_TOKEN,
                debugMessage = "The cart you are trying to access is inactive. " +
                    "This is commonly caused by submitting a stale cart token.",
            )
        }

        return loadCartRetailer(session, retailerToken)
    }

    override fun loadCartRetailer(retailerToken: Token<RETAILER>): CartRetailer {
        return transactor.callReplicaReadOnly { session ->
            loadCartRetailer(session, retailerToken)
        }
    }

    private fun loadCartRetailer(session: ReadSession, retailerToken: Token<RETAILER>): CartRetailer {
        return session.createYawnCriteria(DbRetailerFlattenedTable) { retailers ->
            addEq(retailers.token, retailerToken)
        }.uniqueResult()
            ?.asReadOnly(session)
            ?.cartRetailer
            ?: loadFromReplicatedRetailer(session, retailerToken)
    }

    private fun loadFromReplicatedRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): CartRetailer {
        val cartRetailer = RetailerQueries.loadCartRetailers(session, setOf(retailerToken)).singleOrNull()
            ?: throw notFound(message = "Retailer $retailerToken not found")

        logger.warn(
            message = "Flattened retailer is missing, falling back to the replicated retailer.",
            metadata = mapOf("retailerToken" to retailerToken.id),
        )

        return cartRetailer
    }
}
