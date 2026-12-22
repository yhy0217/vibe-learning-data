package com.faire.layout.persistence

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object NavigationQueries {
    fun getGetAllActiveNodes(
        session: ReadSession,
    ): List<DbNavigationTreeNode> {
        return session.createYawnCriteria(DbNavigationTreeNodeTable) { row ->
            addEq(row.deleted, false)
            addEq(row.active, true)
        }.list()
    }

    fun getNodesByPathIdentifiers(
        session: ReadSession,
        pathIdentifiers: Collection<String>,
    ): List<DbNavigationTreeNode> {
        return session.createYawnCriteria(DbNavigationTreeNodeTable) { row ->
            addIn(row.pathIdentifier, pathIdentifiers)
            addEq(row.deleted, false)
            addEq(row.active, true)
        }.list()
    }
}
