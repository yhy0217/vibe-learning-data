package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandLinkPreorderSignalSourceQueries : EntityQueries<DbBrandLinkPreorderSignalSource>(
    DbBrandLinkPreorderSignalSource::class.java,
) {
    fun findBySettingId(
        session: ReadSession,
        settingId: Id<DbBrandLinkPreorderSyncSetting>,
        excludeDeleted: Boolean = true,
    ): List<DbBrandLinkPreorderSignalSource> {
        return session.createYawnCriteria(DbBrandLinkPreorderSignalSourceTable) { signalSources ->
            addEq(signalSources.preorderSyncSetting.foreignKey, settingId)
            if (excludeDeleted) {
                addEq(signalSources.deleted, false)
            }
            orderAsc(signalSources.id)
        }.list()
    }
}
