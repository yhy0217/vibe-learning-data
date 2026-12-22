package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession

internal object PreorderSignalSourceKeywordsLoader {
    /** Each undeleted signal source the brand selected, with its undeleted keywords normalized once. */
    fun load(
        session: ReadSession,
        preorderSyncSettingId: Id<DbBrandLinkPreorderSyncSetting>,
    ): Map<PreorderSignalSource, PreorderKeywords> {
        val dbSignalSources = BrandLinkPreorderSignalSourceQueries.findBySettingId(session, preorderSyncSettingId)
        val keywordsBySignalSourceId = BrandLinkPreorderKeywordQueries
            .findBySignalSourceIds(session, dbSignalSources.map { it.id })
            .groupBy(
                keySelector = { it.preorderSignalSource.id },
                valueTransform = { it.keyword },
            )
        return dbSignalSources.associate { dbSignalSource ->
            dbSignalSource.source to PreorderKeywords.of(keywordsBySignalSourceId[dbSignalSource.id].orEmpty())
        }
    }
}
