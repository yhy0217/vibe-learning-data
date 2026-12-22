package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode_DbLocalizedDataTable
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CategoryTreeNodeQueries : EntityWithTokenQueries<DbCatalogCategoryTreeNode, CATEGORY_TREE_NODE>(
    DbCatalogCategoryTreeNode::class.java,
) {
    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        token: Token<CATEGORY_TREE_NODE>,
        localeKey: LocaleKey,
    ): DbCatalogCategoryTreeNode.DbLocalizedData? {
        return session.createYawnCriteria(DbCatalogCategoryTreeNode_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.categoryTreeNodeToken, token)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
    }
}
