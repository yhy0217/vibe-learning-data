package com.faire.carts.availability

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductFlattenedTable
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.toCartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads products needed by the availability composite in the standalone availability graph,
 * without going through locale-aware caches — availability decisions only read inventory
 * and state fields.
 */
@Singleton
internal class CartItemAvailabilityProductsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        items: List<CartItemForAvailabilityCheck>,
    ): Map<Token<PRODUCT>, CartProductForCartRetrieval> {
        val productTokens = items.mapToSet { it.productToken }
        if (productTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            productTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductFlattenedTable) { products ->
                        addIn(products.token, chunk)
                    }
                        .list()
                        .map { it.cartProductFlattened.toCartProductForCartRetrieval(localizedName = null) }
                }
                .associateBy { it.token }
        }
    }
}
