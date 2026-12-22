package com.faire.carts.v2

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductCollectionItemTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PREPACK
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsCartItemInventoryFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : CartItemInventoryFetcher.DataLoader {
    override fun getActiveCollectionItems(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, List<CollectionItem>> {
        return transactor.callReplicaReadOnly { session ->
            val productCollectionItems = productCollectionTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnProjectedCriteria(DbProductCollectionItemTable) { productCollectionItems ->
                    addIn(productCollectionItems.productCollectionToken, chunk)
                    val productOptions = join(productCollectionItems.productOption)
                    addNotEq(productOptions.lifecycleState, Product.LifecycleState.SOFT_DELETED)
                    project(
                        ProductCollectionItemDataProjection.create(
                            productCollectionItems.productCollectionToken,
                            productOptions.token,
                            productCollectionItems.quantity,
                        ),
                    )
                }.list()
            }
            productCollectionItems.groupBy { it.productCollectionToken }.mapValues { (_, items) ->
                items.map { item -> CollectionItem(item.productOptionToken, item.quantity) }
            }
        }
    }
}

@YawnProjection
internal data class ProductCollectionItemData(
    val productCollectionToken: Token<PREPACK>,
    val productOptionToken: Token<TokenType.PRODUCT_OPTION>,
    val quantity: Long,
)
