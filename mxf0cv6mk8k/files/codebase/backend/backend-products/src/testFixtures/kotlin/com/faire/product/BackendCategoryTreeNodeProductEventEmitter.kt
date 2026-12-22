// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.categories.linkProductToCategoryTreeNode
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.category.CategoryQueries
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackendCategoryTreeNodeProductEventEmitter @Inject internal constructor(
    private val transactor: Transactor,
    private val serviceEventFixture: ServiceEventFixture,
) : ReplicationBasedProductBuilder.CategoryTreeNodeProductEventEmitter {
    override fun emitCategoryTreeNodeProductEventsForProduct(product: ProductEvent) {
        if (product.taxonomyTypeToken == null) {
            return
        }

        // In tests, we can't emit an event from within a transaction, and we can't pull db entities out of transactions.
        // Therefore, we pull out the necessary info into a data class to emit the event outside of the transaction.
        data class CategoryTreeNodeInfo(
            val token: Token<CATEGORY_TREE_NODE>,
            val categoryTreeName: String,
            val pathIdentifier: String,
        )
        // look up the category tree nodes for the product
        val treeNodeInfo = transactor.callPrimaryReadOnly { session ->
            val categoryTreeNodes = CategoryQueries.getCategoryTreeNodesByTaxonomyTypeTokens(
                session = session,
                tokens = listOfNotNull(product.taxonomyTypeToken),
            )[product.taxonomyTypeToken] ?: listOf()

            categoryTreeNodes.map { dbCategoryTreeNode ->
                CategoryTreeNodeInfo(
                    token = dbCategoryTreeNode.token,
                    categoryTreeName = FAIRE_CATEGORY_TREE,
                    pathIdentifier = dbCategoryTreeNode.pathIdentifier,
                )
            }
        }

        for (categoryTreeNode in treeNodeInfo) {
            serviceEventFixture.linkProductToCategoryTreeNode(
                categoryTreeNodeToken = categoryTreeNode.token,
                brandToken = product.brandToken,
                productToken = product.token,
                categoryTreeName = categoryTreeNode.categoryTreeName,
                categoryTreeNodePathIdentifier = categoryTreeNode.pathIdentifier,
            )
        }
    }
}
