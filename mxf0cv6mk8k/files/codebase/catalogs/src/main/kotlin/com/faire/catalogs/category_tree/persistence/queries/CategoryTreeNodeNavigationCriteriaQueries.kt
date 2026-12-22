package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeNavigationCriteria
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeNavigationCriteriaTable
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object CategoryTreeNodeNavigationCriteriaQueries {
    fun listByNavigationCriteriaToken(
        session: ReadSession,
        token: Token<CATEGORY_NAVIGATION_CRITERIA>,
    ): List<DbCatalogCategoryTreeNodeNavigationCriteria> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeNavigationCriteriaTable) { navigationCriteria ->
            addEq(navigationCriteria.categoryNavigationCriteriaToken, token)
        }.list()
    }
}
