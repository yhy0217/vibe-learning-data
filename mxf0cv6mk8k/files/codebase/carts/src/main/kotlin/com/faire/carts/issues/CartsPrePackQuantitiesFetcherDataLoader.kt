package com.faire.carts.issues

import com.faire.carts.persistence.DbProductCollectionItemTable
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.prepack.PrePackQuantitiesFetcher_ProductOptionToQuantityProjection
import com.faire.proto.data.Product
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPrePackQuantitiesFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : PrePackQuantitiesFetcher.DataLoader {
    override fun loadProductOptionToQuantity(
        productCollectionToProductOptionQuantity: Map<
            Token<PREPACK>,
            PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher,
            >,
        includeItemQuantities: Boolean,
        includeDeletedItems: Boolean,
    ): Set<PrePackQuantitiesFetcher.ProductOptionToQuantity> {
        return transactor.callReplicaReadOnly { session ->
            productCollectionToProductOptionQuantity.keys.chunked(100)
                .mapToSet { chunk ->
                    session.createYawnProjectedCriteria(DbProductCollectionItemTable) { collectionItems ->
                        val productCollections = join(collectionItems.productCollection)
                        val productOptions = join(collectionItems.productOption)

                        if (!includeItemQuantities) {
                            addOr(
                                *chunk.map { collectionToken ->
                                    val simpleCartItem = productCollectionToProductOptionQuantity.getValue(collectionToken)
                                    and(
                                        eq(productOptions.token, simpleCartItem.productOptionToken),
                                        eq(productCollections.token, collectionToken),
                                    )
                                }.toTypedArray(),
                            )
                        } else {
                            addIn(productCollections.token, chunk)
                        }

                        if (!includeDeletedItems) {
                            addNotEq(productOptions.lifecycleState, Product.LifecycleState.SOFT_DELETED)
                        }

                        project(
                            PrePackQuantitiesFetcher_ProductOptionToQuantityProjection.create(
                                productCollectionToken = productCollections.token,
                                productOptionToken = productOptions.token,
                                quantity = collectionItems.quantity,
                            ),
                        )
                    }.list()
                }
                .flatten()
                .toSet()
        }
    }
}
