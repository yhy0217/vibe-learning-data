package com.faire.layout.logged_out_store_type_page

import com.faire.common.toKebabCaseIdentifier
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbGoogleStoreType
import com.faire.layout.persistence.DbGoogleStoreTypeTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)

internal object GoogleStoreTypeQueries {
    /**
     * Snapshots every active store type along with its per-locale translations into in-memory records,
     * keyed by URL slug. The key is the persisted [DbGoogleStoreType.slug] (derived once at write time on
     * the source table), falling back to deriving it from the canonical name for rows replicated before the
     * column existed. When distinct canonical names collapse to the same slug, the alphabetically-first
     * canonical name wins so resolution is deterministic across reloads.
     *
     * Caller must invoke this inside an open Hibernate session because `DbGoogleStoreType.localizedData`
     * is lazy-loaded; the records returned here are safe to hand to a cache (no live Hibernate refs).
     *
     * Issues one criteria query for the active rows, then the per-row `localizedData` dereferences are
     * batched via the global `hibernate.default_batch_fetch_size` setting (50, see
     * `CoreConfigKey.HIBERNATE_DEFAULT_BATCH_FETCH_SIZE`), so the loader runs roughly
     * 1 + ⌈N/50⌉ queries rather than 1 + N.
     */
    fun mapActiveStoreTypeRecordsBySlug(session: ReadSession): Map<String, LocalizedStoreTypeRecord> {
        val recordsWithSlug = session.createYawnCriteria(DbGoogleStoreTypeTable) { types ->
            addEq(types.active, true)
        }.list().map { storeType ->
            val slug = storeType.slug ?: storeType.googleStoreType.toKebabCaseIdentifier()
            slug to storeType.toRecord()
        }

        val recordsBySlug = mutableMapOf<String, LocalizedStoreTypeRecord>()
        for ((slug, record) in recordsWithSlug.sortedBy { (_, record) -> record.canonicalGoogleStoreType }) {
            val existing = recordsBySlug.putIfAbsent(slug, record)
            if (existing != null) {
                logger.warn(
                    message = "Google store type slug collision",
                    metadata = mapOf(
                        "slug" to slug,
                        "storeType1" to existing.canonicalGoogleStoreType,
                        "storeType2" to record.canonicalGoogleStoreType,
                    ),
                )
            }
        }
        return recordsBySlug
    }

    private fun DbGoogleStoreType.toRecord(): LocalizedStoreTypeRecord {
        return LocalizedStoreTypeRecord(
            canonicalGoogleStoreType = googleStoreType,
            translationsByLocaleId = localizedData
                .mapNotNull { data ->
                    data.googleStoreTypeTranslation?.let { translation ->
                        data.localeKey.toLocaleId() to translation
                    }
                }
                .toMap(),
        )
    }
}
