// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.products.toDataClass
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class BackendFetchVariationMapLocalizedDataJobHandler @Inject constructor(
    private val transactor: Transactor,
    // We use the RPC adapter _directly_ because this job _only_ runs when catalogs is the source of truth. If we use
    // the `CatalogsServiceClient` directly, we will participate in shadowing, an incorrect behaviour.
    private val catalogsServiceClient: RPCCatalogsServiceClientAdapter,
) : JobHandler<BackendFetchVariationMapLocalizedDataJob> {

    override fun handle(job: BackendFetchVariationMapLocalizedDataJob): JobRun {
        val currentVersion = transactor.callPrimaryReadOnly { session ->
            MutableProductVariationMapQueries.findSourceVersionByProductToken(session, job.productToken)
        }
        if (job.variationMapVersion != currentVersion) {
            return JobRun.skip("Replicated variation map for ${job.productToken} has been updated")
        }

        val response = catalogsServiceClient.getProductVariationMapLocalizedData(
            InternalGetProductVariationLocalizedDataRequest(
                productToken = job.productToken.id,
                version = job.variationMapVersion,
            ),
        )
        if (response.version != job.variationMapVersion) {
            return JobRun.skip("Source variation map for ${job.productToken} has been updated")
        }

        return transactor.callPrimary { session ->
            val dbVariationMap = MutableProductVariationMapQueries.singleByProductToken(session, job.productToken)
            if (dbVariationMap.sourceVersion != response.version) {
                return@callPrimary JobRun.skip(
                    "Replicated variation map for ${job.productToken} has been updated before update",
                )
            }

            val dbEntriesByName = dbVariationMap.entries.associateBy { it.name }
            for (entry in response.entries) {
                val dbEntry = dbEntriesByName.getValue(EntryName(entry.name!!))
                syncTranslations(session, dbEntry, entry.translations)

                val dbValuesByValue = dbEntry.valueEntries.associateBy { it.value }
                for (value in entry.values) {
                    val dbValue = dbValuesByValue.getValue(value.value_!!)
                    syncTranslations(session, dbValue, value.translations)
                }
            }
            JobRun.done()
        }
    }

    private fun upsert(
        session: WriteSession,
        dbEntry: DbBackendProductVariationMapEntry,
        localeKey: LocaleKey,
        nameTranslation: Translation,
    ): DbBackendProductVariationMapEntry.DbLocalizedData {
        val existing = session.createYawnCriteria(DbBackendProductVariationMapEntry_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.productVariationMapEntry, dbEntry.id)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
        if (existing != null) {
            existing.nameTranslation.syncToTranslation(session, nameTranslation)
            return existing
        }
        return DbBackendProductVariationMapEntry.DbLocalizedData.create(
            session = session,
            mapEntry = dbEntry,
            localeKey = localeKey,
            nameTranslation = nameTranslation,
        )
    }

    private fun upsert(
        session: WriteSession,
        dbEntryValue: DbBackendProductVariationMapEntryValue,
        localeKey: LocaleKey,
        valueTranslation: Translation,
    ): DbBackendProductVariationMapEntryValue.DbLocalizedData {
        val existing = session.createYawnCriteria(DbBackendProductVariationMapEntryValue_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.productVariationMapEntryValue, dbEntryValue.id)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
        if (existing != null) {
            existing.valueTranslation.syncToTranslation(session, valueTranslation)
            return existing
        }
        return DbBackendProductVariationMapEntryValue.DbLocalizedData.create(
            session = session,
            mapEntryValue = dbEntryValue,
            localeKey = localeKey,
            valueTranslation = valueTranslation,
        )
    }

    private fun syncTranslations(
        session: WriteSession,
        dbEntry: DbBackendProductVariationMapEntry,
        translations: List<InternalGetProductVariationLocalizedDataResponse.Translation>,
    ) {
        val translationsByLocaleKey = translations.associate { LocaleKey.fromProto(it.localeKey!!) to it.toDataClass() }
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = dbEntry.localizedData,
            createsAndUpdates = translationsByLocaleKey.entries,
            getUniqueIdentifierFromInput = { it.key },
            getUniqueIdentifierFromDbEntity = { it.localeKey },
            createDbEntity = { (localeKey, nameTranslation) ->
                dbEntry.localizedData.add(upsert(session, dbEntry, localeKey, nameTranslation))
            },
            updateDbEntity = { dbEntity, (_, nameTranslation) ->
                dbEntity.nameTranslation.syncToTranslation(session, nameTranslation)
            },
            deleteDbEntity = { dbEntity ->
                dbEntry.localizedData.remove(dbEntity)
            },
        )
    }

    private fun syncTranslations(
        session: WriteSession,
        dbEntryValue: DbBackendProductVariationMapEntryValue,
        translations: List<InternalGetProductVariationLocalizedDataResponse.Translation>,
    ) {
        val translationsByLocaleKey = translations.associate { LocaleKey.fromProto(it.localeKey!!) to it.toDataClass() }
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = dbEntryValue.localizedData,
            createsAndUpdates = translationsByLocaleKey.entries,
            getUniqueIdentifierFromInput = { it.key },
            getUniqueIdentifierFromDbEntity = { it.localeKey },
            createDbEntity = { (localeKey, valueTranslation) ->
                dbEntryValue.localizedData.add(upsert(session, dbEntryValue, localeKey, valueTranslation))
            },
            updateDbEntity = { dbEntity, (_, valueTranslation) ->
                dbEntity.valueTranslation.syncToTranslation(session, valueTranslation)
            },
            deleteDbEntity = { dbEntity ->
                dbEntryValue.localizedData.remove(dbEntity)
            },
        )
    }
}
