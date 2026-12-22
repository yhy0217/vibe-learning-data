package com.faire.layout.persistence

import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.applyIf
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbCategoryNavigationCriteria] in layout.
 */
internal object CategoryNavigationCriteriaQueries : EntityWithTokenQueries<
    DbCategoryNavigationCriteria,
    CATEGORY_NAVIGATION_CRITERIA,
    >(DbCategoryNavigationCriteria::class.java) {
    fun listAllCriteriaWithLinkedNodes(
        session: ReadSession,
        includeInactiveNodes: Boolean = false,
    ): List<DbCategoryNavigationCriteria> {
        return session.createYawnCriteria(DbCategoryNavigationCriteriaTable) { criteria ->
            val linkedCategoryNodes = join(criteria.linkedCategoryTreeNodes)
            addIsNotNull(linkedCategoryNodes.pathIdentifier)
            applyIf(!includeInactiveNodes) {
                addEq(linkedCategoryNodes.active, true)
            }
            addEq(linkedCategoryNodes.deleted, false)
            addEq(criteria.deleted, false)
        }.list()
    }

    fun listAllCriteriaWithLinkedNavigationNodes(
        session: ReadSession,
        includeInactiveNodes: Boolean = false,
    ): List<DbCategoryNavigationCriteria> {
        return session.createYawnCriteria(DbCategoryNavigationCriteriaTable) { criteria ->
            val linkedNavigationNodes = join(criteria.linkedNavigationTreeNodes)
            addIsNotNull(linkedNavigationNodes.pathIdentifier)
            applyIf(!includeInactiveNodes) {
                addEq(linkedNavigationNodes.active, true)
            }
            addEq(linkedNavigationNodes.deleted, false)
            addEq(criteria.deleted, false)
        }.list()
    }
}
