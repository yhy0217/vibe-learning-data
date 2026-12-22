package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.mapToSet
import com.faire.persistence.WriteSession
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

@Singleton
internal class PreorderSyncSettingsPersistor @Inject constructor(
    private val settingFactory: DbBrandLinkPreorderSyncSetting.Factory,
    private val signalSourceFactory: DbBrandLinkPreorderSignalSource.Factory,
    private val keywordFactory: DbBrandLinkPreorderKeyword.Factory,
) {
    fun save(session: WriteSession, dbBrandLink: DbBrandLink, newPreorderSyncSettings: PreorderSyncSettings) {
        val dbPreorderSyncSetting = createOrUpdatePreorderSyncSetting(
            session = session,
            dbBrandLink = dbBrandLink,
            newPreorderSyncSettings = newPreorderSyncSettings,
        )
        savePreorderSignalSources(
            session = session,
            dbPreorderSyncSetting = dbPreorderSyncSetting,
            requestedSignalSources = newPreorderSyncSettings.preorderSignalSources,
        )
    }

    private fun createOrUpdatePreorderSyncSetting(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        newPreorderSyncSettings: PreorderSyncSettings,
    ): DbBrandLinkPreorderSyncSetting {
        val values = newPreorderSyncSettings.toPreorderSyncSettingValues()
        val dbExistingSetting = BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, dbBrandLink.id)
        return dbExistingSetting?.apply { update(values) }
            ?: settingFactory.create(session = session, dbBrandLink = dbBrandLink, values = values)
    }

    private fun savePreorderSignalSources(
        session: WriteSession,
        dbPreorderSyncSetting: DbBrandLinkPreorderSyncSetting,
        requestedSignalSources: List<PreorderSignalSourceProto>,
    ) {
        val requestedSignalSourcesBySourceName = requestedSignalSources.associateBy { requestedSource ->
            PreorderSignalSource.valueOf(requestedSource.source!!.name)
        }
        val dbSignalSourcesBySourceName = BrandLinkPreorderSignalSourceQueries
            .findBySettingId(session, dbPreorderSyncSetting.id, excludeDeleted = false)
            .associateBy { dbSignalSource -> dbSignalSource.source }
        val dbKeywordsBySignalSourceId = BrandLinkPreorderKeywordQueries
            .findBySignalSourceIds(
                session = session,
                signalSourceIds = dbSignalSourcesBySourceName.values.map { dbSignalSource -> dbSignalSource.id },
                excludeDeleted = false,
            )
            .groupBy { dbKeyword -> dbKeyword.preorderSignalSource.id }
        for (dbSignalSource in dbSignalSourcesBySourceName.values) {
            if (dbSignalSource.source !in requestedSignalSourcesBySourceName) {
                clearPreorderSignalSourceKeywords(
                    session = session,
                    dbSignalSource = dbSignalSource,
                    dbExistingKeywords = dbKeywordsBySignalSourceId[dbSignalSource.id].orEmpty(),
                )
                setDeletionState(session, dbSignalSource, deleted = true)
            }
        }
        for ((source, requestedSignalSource) in requestedSignalSourcesBySourceName) {
            val dbExistingSource = dbSignalSourcesBySourceName[source]
            val dbSignalSource = if (dbExistingSource == null) {
                signalSourceFactory.create(
                    session = session,
                    dbPreorderSyncSetting = dbPreorderSyncSetting,
                    source = source,
                )
            } else {
                setDeletionState(session, dbExistingSource, deleted = false)
                dbExistingSource
            }
            if (source.usesKeywords) {
                savePreorderSignalSourceKeywords(
                    session = session,
                    dbSignalSource = dbSignalSource,
                    dbExistingKeywords = dbExistingSource?.let { dbKeywordsBySignalSourceId[it.id] }.orEmpty(),
                    requestedKeywords = requestedSignalSource.preorderKeywords.mapToSet { keyword -> keyword.trim() },
                )
            }
        }
    }

    private fun clearPreorderSignalSourceKeywords(
        session: WriteSession,
        dbSignalSource: DbBrandLinkPreorderSignalSource,
        dbExistingKeywords: List<DbBrandLinkPreorderKeyword>,
    ) {
        savePreorderSignalSourceKeywords(
            session = session,
            dbSignalSource = dbSignalSource,
            dbExistingKeywords = dbExistingKeywords,
            requestedKeywords = setOf(),
        )
    }

    private fun savePreorderSignalSourceKeywords(
        session: WriteSession,
        dbSignalSource: DbBrandLinkPreorderSignalSource,
        dbExistingKeywords: List<DbBrandLinkPreorderKeyword>,
        requestedKeywords: Set<String>,
    ) {
        for (dbKeyword in dbExistingKeywords) {
            setDeletionState(session, dbKeyword, deleted = dbKeyword.keyword !in requestedKeywords)
        }
        val existingKeywords = dbExistingKeywords.mapToSet { dbKeyword -> dbKeyword.keyword }
        for (keyword in requestedKeywords - existingKeywords) {
            keywordFactory.create(session = session, dbPreorderSignalSource = dbSignalSource, keyword = keyword)
        }
    }

    private fun setDeletionState(
        session: WriteSession,
        dbSignalSource: DbBrandLinkPreorderSignalSource,
        deleted: Boolean,
    ) {
        if (dbSignalSource.deleted != deleted) {
            dbSignalSource.deleted = deleted
            session.update(dbSignalSource)
        }
    }

    private fun setDeletionState(session: WriteSession, dbKeyword: DbBrandLinkPreorderKeyword, deleted: Boolean) {
        if (dbKeyword.deleted != deleted) {
            dbKeyword.deleted = deleted
            session.update(dbKeyword)
        }
    }
}
