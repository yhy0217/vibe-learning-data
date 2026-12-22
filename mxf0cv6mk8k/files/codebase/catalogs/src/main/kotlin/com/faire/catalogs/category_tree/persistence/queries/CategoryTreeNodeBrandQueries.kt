package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrand
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrandTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CategoryTreeNodeBrandQueries {
    fun getOrNull(
        session: ReadSession,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        brandToken: Token<BRAND>,
    ): DbCatalogCategoryTreeNodeBrand? {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeBrandTable) { treeNodeBrand ->
            addEq(treeNodeBrand.categoryTreeNodeToken, categoryTreeNodeToken)
            addEq(treeNodeBrand.brandToken, brandToken)
        }.uniqueResult()
    }

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbCatalogCategoryTreeNodeBrand> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeBrandTable) { treeNodeBrand ->
            addEq(treeNodeBrand.brandToken, brandToken)
            addEq(treeNodeBrand.deleted, false)
        }.list()
    }

    fun findAllByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbCatalogCategoryTreeNodeBrand> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeBrandTable) { treeNodeBrand ->
            addEq(treeNodeBrand.brandToken, brandToken)
        }.list()
    }
}
