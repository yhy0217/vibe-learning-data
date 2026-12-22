package com.faire.catalogs.localization.backfill

import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import com.faire.localization.addEqIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.translator.client.ForTranslationBackfill
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogProductVariationMapEntryUserTranslationsToDynamoBackfill @Inject constructor(
    transactor: Transactor,
    @ForTranslationBackfill translationClient: TranslationClient,
) : CatalogEntityUserTranslationsToDynamoBackfill<DbCatalogProductVariationMapEntry>(
    transactor = transactor,
    translationClient = translationClient,
) {

    override fun criteria(
        session: ReadSession,
    ): EntityYawnQueryBuilder<DbCatalogProductVariationMapEntry, *> {
        // The variation map's product is a getter over a @OneToMany, not a Yawn-navigable association,
        // so the soft-deleted filter is applied per-entity when requests are built instead of in the query.
        return session.createYawnCriteria(DbCatalogProductVariationMapEntryTable)
    }

    override fun buildRequests(
        session: ReadSession,
        entity: DbCatalogProductVariationMapEntry,
    ): List<WriteTranslationForLocaleRequestData> {
        // Skip entities whose product is soft-deleted: it will never need translations again.
        if (ProductQueries.findAllNonDeletedByTokens(session, setOf(entity.productToken)).isEmpty()) return listOf()

        val localizableStringId = entity.nameLocalizableStringId ?: return listOf()

        return buildRequestsForColumn(
            session = session,
            entity = entity,
            sourceText = entity.name.toString(),
            localizableStringId = localizableStringId,
        )
    }

    private fun buildRequestsForColumn(
        session: ReadSession,
        entity: DbCatalogProductVariationMapEntry,
        sourceText: String,
        localizableStringId: LocalizableStringIdentifier,
    ): List<WriteTranslationForLocaleRequestData> {
        val userTranslations = queryUserTranslations(session, entity)

        return userTranslations.map { translation ->
            WriteTranslationForLocaleRequestData(
                localizableStringId = LocalizableStringId(
                    rootEntityId = entity.rootEntityToken().id,
                    field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
                    stringId = localizableStringId.value,
                ),
                locale = translation.localeKey,
                text = sourceText,
                source = TranslationSource.USER,
                version = entity.version,
            )
        }
    }

    private fun queryUserTranslations(
        session: ReadSession,
        entity: DbCatalogProductVariationMapEntry,
    ): List<DbCatalogTranslation> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, "product_variation_map_entries")
            addEq(entityMappings.entityColumnName, "name")
            addEqIdentifier(translation, LocalizableEntityId(entity.id))
            addEq(translation.source, TranslationSource.USER)
        }.list()
    }
}
