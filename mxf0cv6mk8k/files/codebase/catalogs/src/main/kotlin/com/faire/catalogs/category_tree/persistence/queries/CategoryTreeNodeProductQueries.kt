package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProductTable
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object CategoryTreeNodeProductQueries {
    fun getOrNull(
        session: ReadSession,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        productToken: Token<PRODUCT>,
    ): DbCatalogCategoryTreeNodeProduct? {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { products ->
            addEq(products.categoryTreeNodeToken, categoryTreeNodeToken)
            addEq(products.productToken, productToken)
        }.uniqueResult()
    }

    fun exists(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { products ->
            addEq(products.productToken, productToken)
            addEq(products.categoryTreeNodeToken, categoryTreeNodeToken)
        }.exists()
    }

    fun getIdsForCategoryTreeNodeAfter(
        session: ReadSession,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        lastId: Id<DbCatalogCategoryTreeNodeProduct>?,
        limit: Int,
    ): List<Id<DbCatalogCategoryTreeNodeProduct>> {
        return session.createYawnProjectedCriteria(DbCatalogCategoryTreeNodeProductTable) { products ->
            addEq(products.categoryTreeNodeToken, categoryTreeNodeToken)
            addEq(products.deleted, false)
            if (lastId != null) {
                addGt(products.id, lastId)
            }
            orderAsc(products.id)
            project(products.id)
        }.maxResults(limit).list()
    }

    fun getUndeletedByIds(
        session: ReadSession,
        ids: Collection<Id<DbCatalogCategoryTreeNodeProduct>>,
    ): List<DbCatalogCategoryTreeNodeProduct> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { products ->
            addIn(products.id, ids)
            addEq(products.deleted, false)
        }.list()
    }
}
