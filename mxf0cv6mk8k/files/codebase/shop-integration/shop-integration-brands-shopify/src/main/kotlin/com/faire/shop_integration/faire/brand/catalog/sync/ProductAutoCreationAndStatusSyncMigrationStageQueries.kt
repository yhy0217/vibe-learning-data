package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

internal object ProductAutoCreationAndStatusSyncMigrationStageQueries {
    fun findByBrandLinkToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): DbProductAutoCreationAndStatusSyncMigrations? {
        return session.createYawnCriteria(DbProductAutoCreationAndStatusSyncMigrationsTable) { migrations ->
            addEq(migrations.brandLinkId, brandLinkId)
        }.uniqueResult()
    }
}
