package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object NavigationTreeNodeQueries : EntityWithTokenQueries<DbNavigationTreeNode, NAVIGATION_TREE_NODE>(
    DbNavigationTreeNode::class.java,
) {
    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        keys: Set<Pair<Token<NAVIGATION_TREE_NODE>, LocaleKey>>,
    ): Map<Pair<Token<NAVIGATION_TREE_NODE>, LocaleKey>, DbNavigationTreeNode.DbLocalizedData> {
        val entities = session.createYawnCriteria(DbNavigationTreeNode_DbLocalizedDataTable) { localizedData ->
            addIn(localizedData.cid.navigationTreeNodeToken, keys.mapToSet { it.first })
            addIn(localizedData.cid.localeId, keys.mapToSet { it.second })
        }.list()

        return entities.associateBy { it.cid.navigationTreeNodeToken to it.cid.localeId }
            .getAllIfPresent(keys)
    }

    /**
     * Bulk-loads images for the given nodes in a single query, avoiding the per-node lazy load of
     * [DbNavigationTreeNode.images].
     */
    fun getImagesByNodeTokens(
        session: ReadSession,
        nodeTokens: Collection<Token<NAVIGATION_TREE_NODE>>,
    ): Map<Token<NAVIGATION_TREE_NODE>, Set<DbLayoutImage>> {
        if (nodeTokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbNavigationTreeNodeTable) { nodes ->
            join(nodes.images)
            addIn(nodes.token, nodeTokens)
        }.list().associate { it.token to it.images }
    }
}
