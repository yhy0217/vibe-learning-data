package com.faire.carts.replication

import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.ProductQueries
import com.faire.catalogs.products.BaseEnsureProductReplicationService
import com.faire.catalogs.products.BaseEnsureProductReplicationService_ProductAndProductOptionJoinedProjection
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Checks if the products and product options are replicated to the cart's replica database. If not, it fetches them
 * from monolith and catalogs and publishes the events to the cart's consumer synchronously.
 */
@Singleton
internal class EnsureProductReplicationToCartsService @Inject internal constructor(
    private val transactor: Transactor,
) : BaseEnsureProductReplicationService<
    ProductEventConsumer,
    ProductOptionEventConsumer,
    >(logger) {

    override fun getLocalProductAndProductOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<ProductAndProductOptionJoined> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductOptionTable) { productOption ->
                addIn(productOption.token, productOptionTokens)
                project(
                    BaseEnsureProductReplicationService_ProductAndProductOptionJoinedProjection.create(
                        productOptionToken = productOption.token,
                        productToken = productOption.productToken,
                    ),
                )
            }.set()
        }
    }

    override fun filterLocalProducts(productTokens: Set<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.filterExistingTokens(session, productTokens)
        }
    }

    fun checkAndForceProductsReplicationFromCartItems(cartItemTokens: Collection<Token<CART_ITEM>>) {
        if (cartItemTokens.isEmpty()) {
            return
        }

        val productOptionTokens = transactor.callReplicaReadOnly { session ->
            cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnProjectedCriteria(DbCartItemTable) { cartItem ->
                    addIn(cartItem.token, chunk)
                    project(cartItem.productOptionToken)
                }.list()
            }.toSet()
        }

        checkAndReplicateProductOptionsImpl(productOptionTokens, throwOnFailure = true)
    }

    /**
     * The options of the lines of [cartToken] named by [cartItemTokens], so that a caller can replicate them together
     * with the options it already knows about. A token that names no line of this cart contributes nothing.
     */
    fun findProductOptionTokensForCartItemsInCart(
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Set<Token<PRODUCT_OPTION>> {
        if (cartItemTokens.isEmpty()) {
            return setOf()
        }

        return transactor.callReplicaReadOnly { session ->
            CartItemQueries.findCartItemIdentitiesInCart(
                session = session,
                cartToken = cartToken,
                cartItemTokens = cartItemTokens,
            )
        }.values.mapToSet { it.productOptionToken }
    }

    fun checkAndForceProductOptionReplication(optionTokens: Set<Token<PRODUCT_OPTION>>) {
        if (optionTokens.isEmpty()) {
            return
        }

        checkAndReplicateProductOptionsImpl(optionTokens, throwOnFailure = true)
    }
}
