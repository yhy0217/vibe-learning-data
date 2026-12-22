package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides an implementation of a service helper that will link a product and category tree node.
 */
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@Singleton
internal class LinkProductCategoryTreeNodeHelper @Inject constructor(
    private val transactor: Transactor,
    private val dbCategoryTreeNodeProductFactory: DbCatalogCategoryTreeNodeProduct.Factory,
    private val productFetcher: CatalogProductFetcher,
) {
    fun linkProductToCategoryTreeNode(
        productToken: Token<PRODUCT>,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    ) {
        check(!transactor.inTransaction()) {
            "Can not call within a transaction."
        }

        transactor.callPrimary { session ->
            if (CategoryTreeNodeProductQueries.exists(session, productToken, categoryTreeNodeToken)) {
                return@callPrimary
            }

            val productReference = productFetcher.findReferenceByToken(session, productToken)
            val categoryTreeNode: DbCatalogCategoryTreeNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNodeToken)
            dbCategoryTreeNodeProductFactory.link(session, categoryTreeNode, productReference)
        }
    }

    fun resetCategoryTreeNodeProductLinks(
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        categoryTreeNodeTokens: Set<Token<CATEGORY_TREE_NODE>>,
    ) {
        check(!transactor.inTransaction()) {
            "Can not call within a transaction."
        }

        transactor.callPrimary { session ->
            resetCategoryTreeNodeProductLinksInSession(
                session = session,
                product = productFetcher.findReferenceByToken(session, productToken),
                taxonomyTypeToken = taxonomyTypeToken,
                dbTaxonomyLinkedCategoryTreeNodes = taxonomyTypeToken
                    ?.let { CatalogCategoryQueries.getCategoryTreeNodesForTaxonomyType(session, it) }
                    .orEmpty(),
                categoryTreeNodeTokens = categoryTreeNodeTokens,
            )
        }
    }

    /**
     * Links [product] to exactly [categoryTreeNodeTokens], reviving or soft-deleting existing links as needed.
     *
     * [dbTaxonomyLinkedCategoryTreeNodes] must be the category tree nodes linked to [taxonomyTypeToken]. Callers pass
     * them in so a transaction that already loaded them does not query them again.
     */
    fun resetCategoryTreeNodeProductLinksInSession(
        session: WriteSession,
        product: DbProductReference,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        dbTaxonomyLinkedCategoryTreeNodes: List<DbCatalogCategoryTreeNode>,
        categoryTreeNodeTokens: Set<Token<CATEGORY_TREE_NODE>>,
    ) {
        // If any of the new taxonomy type category tree nodes are not bound to the taxonomy type rows, throw notFound()
        val taxonomyTypeCategoryTreeNodeTokens = dbTaxonomyLinkedCategoryTreeNodes.mapToSet { it.token }
        val missingRequestedTreeNodeTokens = categoryTreeNodeTokens - taxonomyTypeCategoryTreeNodeTokens
        if (missingRequestedTreeNodeTokens.isNotEmpty()) {
            throw notFound(
                entityTokens = missingRequestedTreeNodeTokens,
                message = "One or more category tree nodes are not linked to taxonomy type [$taxonomyTypeToken]." +
                    " $missingRequestedTreeNodeTokens",
            )
        }

        val existingRows: List<DbCatalogCategoryTreeNodeProduct> = CatalogCategoryQueries.getCategoryTreeNodeProducts(
            session = session,
            productToken = product.token,
            includeDeleted = true,
        )
        for (row in existingRows) {
            if (row.categoryTreeNodeToken in categoryTreeNodeTokens && row.deleted) {
                row.deleted = false
                session.update(row)
            } else if (row.categoryTreeNodeToken !in categoryTreeNodeTokens && !row.deleted) {
                row.deleted = true
                session.update(row)
            }
        }

        val existingNodeTokens = existingRows.mapToSet { it.categoryTreeNodeToken }
        for (categoryTreeNode in dbTaxonomyLinkedCategoryTreeNodes) {
            if (categoryTreeNode.token !in categoryTreeNodeTokens) continue
            if (categoryTreeNode.token in existingNodeTokens) continue

            dbCategoryTreeNodeProductFactory.link(session, categoryTreeNode, product)
        }
    }
}
