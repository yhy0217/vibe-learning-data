package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

internal object BrandLinkPreorderSyncSettingQueries : EntityQueries<DbBrandLinkPreorderSyncSetting>(
    DbBrandLinkPreorderSyncSetting::class.java,
) {
    fun singleOrNullByBrandLinkId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): DbBrandLinkPreorderSyncSetting? {
        return session.createYawnCriteria(DbBrandLinkPreorderSyncSettingTable) { settings ->
            addEq(settings.brandLink.foreignKey, brandLinkId)
        }.uniqueResult()
    }

    fun usesPreorderSignal(
        session: ReadSession,
        dbPreorderSyncSetting: DbBrandLinkPreorderSyncSetting,
        preorderSignalSource: PreorderSignalSource,
    ): Boolean {
        return BrandLinkPreorderSignalSourceQueries.findBySettingId(session, dbPreorderSyncSetting.id)
            .any { dbSignalSource -> dbSignalSource.source == preorderSignalSource }
    }
}
