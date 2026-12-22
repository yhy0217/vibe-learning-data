package com.faire.carts.availability

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.toCartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads product options needed by the availability composite in the standalone availability graph,
 * without going through locale-aware caches — availability decisions only read inventory and
 * state fields.
 */
@Singleton
internal class CartItemAvailabilityProductOptionsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        items: List<CartItemForAvailabilityCheck>,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> {
        return load(items.mapToSet { it.productOptionToken })
    }

    fun load(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            val dbFlattenedOptions = productOptionTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptions ->
                        addIn(productOptions.token, chunk)
                    }
                        .list()
                        .filter { it.cartProductOptionFlattened != null }
                }

            dbFlattenedOptions.associate { dbFlattenedOption ->
                val productOption = dbFlattenedOption.cartProductOptionFlattened!!.toCartProductOptionForCartRetrieval(
                    localizedVariationFields = null,
                    englishVariationFields = null,
                    availableQuantity = dbFlattenedOption.availableUnits,
                )
                productOption.token to productOption
            }
        }
    }
}
