package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbListingQualityCategoryTreeNodeProductReferenceTable
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

object ListingQualityCategoryTreeNodeQueries {
    /**
     * Fetches category tree node path identifiers for all categories a product belongs to, regardless
     * of tree level. Each path identifier encodes its full ancestor chain (e.g. "c1|c2|c3"), so callers
     * can determine ancestor/descendant relationships by comparing or prefix-matching these strings.
     */
    fun fetchTreeNodePathIdentifiersByProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<String> {
        return session.createYawnProjectedCriteria(DbListingQualityCategoryTreeNodeProductReferenceTable) { treeNodeProducts ->
            val categoryTreeNodes = join(treeNodeProducts.categoryTreeNode)
            addEq(treeNodeProducts.productToken, productToken)
            addEq(treeNodeProducts.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addEq(categoryTreeNodes.categoryTreeName, FAIRE_CATEGORY_TREE)

            project(categoryTreeNodes.pathIdentifier)
        }
            .list()
    }
}
