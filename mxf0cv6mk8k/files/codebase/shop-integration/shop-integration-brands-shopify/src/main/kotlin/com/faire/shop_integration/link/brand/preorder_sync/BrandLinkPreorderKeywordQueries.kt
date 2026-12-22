package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandLinkPreorderKeywordQueries : EntityQueries<DbBrandLinkPreorderKeyword>(
    DbBrandLinkPreorderKeyword::class.java,
) {
    fun findBySignalSourceIds(
        session: ReadSession,
        signalSourceIds: Collection<Id<DbBrandLinkPreorderSignalSource>>,
        excludeDeleted: Boolean = true,
    ): List<DbBrandLinkPreorderKeyword> {
        if (signalSourceIds.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbBrandLinkPreorderKeywordTable) { keywords ->
            addIn(keywords.preorderSignalSource.foreignKey, signalSourceIds)
            if (excludeDeleted) {
                addEq(keywords.deleted, false)
            }
            orderAsc(keywords.id)
        }.list()
    }
}
