package com.faire.carts

import com.faire.api.ApiException
import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbProductCollection
import com.faire.carts.persistence.DbProductCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.getIdentifyingCartItem
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartPrepackDataFetcher @Inject constructor(
    private val prePackQuantitiesFetcher: PrePackQuantitiesFetcher,
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
) {
    fun getPrepackDataForCartItems(
        cartItemsByCollectionToken: Map<Token<PREPACK>, List<CartItem>>,
    ): Map<Token<PREPACK>, PrepackData> {
        return transactor.callReplicaReadOnly { session ->
            val validPrepackTokensToDescriptions = findProductCollectionsByToken(
                session,
                cartItemsByCollectionToken.keys,
            )
                .associateBy { it.token }
                .mapValues { (_, productCollection) ->
                    val prefix = stringTranslator.get("product_based_collections.edit.product_selling_method.prepack")
                    "$prefix ${productCollection.getPrepackStructure()}"
                }

            val singleCartItemForPrepack = validPrepackTokensToDescriptions.mapValues { (collectionToken, _) ->
                cartItemsByCollectionToken.getValue(collectionToken).getIdentifyingCartItem()
            }

            val prepackQuantities = prePackQuantitiesFetcher.getQuantities(
                productCollectionToProductOptionQuantity = singleCartItemForPrepack.mapValues { (_, cartItem) ->
                    PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher(
                        productOptionToken = cartItem.productOptionToken!!.toToken(),
                        quantity = cartItem.quantity!!,
                    )
                },
                includeItemQuantities = true,
                includeDeleteItems = true,
            )

            cartItemsByCollectionToken.keys.associateWith { token ->
                PrepackData(
                    description = validPrepackTokensToDescriptions.getValue(token),
                    cartItem = singleCartItemForPrepack.getValue(token),
                    quantity = prepackQuantities.getValue(token).prepackQuantity,
                    itemQuantities = prepackQuantities.getValue(token).itemQuantitiesPerPrepack ?: mapOf(),
                )
            }
        }
    }

    private fun findProductCollectionsByToken(
        session: ReadSession,
        tokens: Collection<Token<PREPACK>>,
    ): List<DbProductCollection> {
        val dbCollections = tokens.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { tokensChunk ->
                session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
                    addIn(productCollections.token, tokensChunk)
                }.list()
            }

        if (dbCollections.size != tokens.size) {
            throw ApiException.notFound()
        }

        return dbCollections
    }
}

internal data class PrepackData(
    val description: String,
    // Many of the fields for the prepack item should be the same for all the cart items composing it, so we just take
    // a single item here for convenience.
    val cartItem: CartItem,
    val quantity: Long,

    // item ratios to store quantity of each product option per prepack
    val itemQuantities: Map<Token<PRODUCT_OPTION>, Long> = mapOf(),
)
