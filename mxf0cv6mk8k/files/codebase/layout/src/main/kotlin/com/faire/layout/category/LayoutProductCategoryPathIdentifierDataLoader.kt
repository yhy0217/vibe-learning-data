package com.faire.layout.category

import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.layout.persistence.DbCategoryTreeNodeProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PRODUCT_TOKEN_BATCH_SIZE = 500

/**
 * Resolves a product's category path identifiers from Layout's own `category_tree_node_products` replica.
 *
 * Ported from `SearchProductCategoryPathIdentifierDataLoader`, which reads the same replicated shape. The batch
 * size is a constant rather than search's setting: that setting is tuned for search's bulk product loads, and
 * this path resolves one product per request.
 */
@Singleton
internal class LayoutProductCategoryPathIdentifierDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductCategoryPathIdentifierFetcher.DataLoader {
    override fun fetchProductCategories(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, Set<String>> {
        return transactor.callReplicaReadOnly { session ->
            productTokens
                .chunked(PRODUCT_TOKEN_BATCH_SIZE)
                .map { chunk ->
                    val productCategoryInfo =
                        session.createYawnProjectedCriteria(DbCategoryTreeNodeProductTable) { products ->
                            val categoryTreeNodes = join(products.categoryTreeNode)
                            addIn(products.cid.productToken, chunk)
                            addEq(products.deleted, false)
                            addEq(categoryTreeNodes.deleted, false)
                            project(
                                LayoutProductCategoryPathIdentifierDataLoader_ProductCategoryInfoProjection.create(
                                    productToken = products.cid.productToken,
                                    pathIdentifier = categoryTreeNodes.pathIdentifier,
                                ),
                            )
                        }
                            .list()
                            .groupBy { it.productToken }

                    chunk.associateWith { productToken -> productCategoryInfo[productToken] ?: listOf() }
                }
                .asSequence()
                .flatMap { it.entries }
                .associate { (key, value) ->
                    key to value.mapToSet { ProductCategoryPathIdentifierFetcher.getCategoryCacheKey(it.pathIdentifier) }
                }
        }
    }

    @YawnProjection
    internal data class ProductCategoryInfo(
        val productToken: Token<PRODUCT>,
        val pathIdentifier: String,
    )
}
