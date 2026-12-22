package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object CategoryTreeNodeQueries : EntityWithTokenQueries<DbCategoryTreeNode, CATEGORY_TREE_NODE>(
    DbCategoryTreeNode::class.java,
) {
    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        keys: Set<Pair<Token<CATEGORY_TREE_NODE>, LocaleKey>>,
    ): Map<Pair<Token<CATEGORY_TREE_NODE>, LocaleKey>, DbCategoryTreeNode.DbLocalizedData> {
        val entities = session.createYawnCriteria(DbCategoryTreeNode_DbLocalizedDataTable) { localizedData ->
            addIn(localizedData.cid.categoryTreeNodeToken, keys.mapToSet { it.first })
            addIn(localizedData.cid.localeId, keys.mapToSet { it.second })
        }.list()

        return entities.associateBy { it.cid.categoryTreeNodeToken to it.cid.localeId }
            .getAllIfPresent(keys)
    }
}
