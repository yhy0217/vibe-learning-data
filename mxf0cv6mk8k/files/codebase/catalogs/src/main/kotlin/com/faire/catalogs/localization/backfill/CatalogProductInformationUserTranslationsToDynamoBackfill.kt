package com.faire.catalogs.localization.backfill

import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.entities.DbCatalogProductInformationTable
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
import com.faire.proto.data.Product
import com.faire.translator.client.ForTranslationBackfill
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogProductInformationUserTranslationsToDynamoBackfill @Inject constructor(
    transactor: Transactor,
    @ForTranslationBackfill translationClient: TranslationClient,
) : CatalogEntityUserTranslationsToDynamoBackfill<DbCatalogProductInformation>(
    transactor = transactor,
    translationClient = translationClient,
) {

    override fun criteria(
        session: ReadSession,
    ): EntityYawnQueryBuilder<DbCatalogProductInformation, *> {
        // Skip entities whose product is soft-deleted: it will never need translations again.
        return session.createYawnCriteria(DbCatalogProductInformationTable) { entity ->
            val product = join(entity.product)
            addNotEq(product.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }
    }

    override fun buildRequests(
        session: ReadSession,
        entity: DbCatalogProductInformation,
    ): List<WriteTranslationForLocaleRequestData> {
        val localizableStringId = entity.fieldContentLocalizableStringId ?: return listOf()

        return buildRequestsForColumn(
            session = session,
            entity = entity,
            sourceText = entity.fieldContent,
            localizableStringId = localizableStringId,
        )
    }

    private fun buildRequestsForColumn(
        session: ReadSession,
        entity: DbCatalogProductInformation,
        sourceText: String,
        localizableStringId: LocalizableStringIdentifier,
    ): List<WriteTranslationForLocaleRequestData> {
        val userTranslations = queryUserTranslations(session, entity)

        return userTranslations.map { translation ->
            WriteTranslationForLocaleRequestData(
                localizableStringId = LocalizableStringId(
                    rootEntityId = entity.rootEntityToken().id,
                    field = LocalizableField.PRODUCT_INFORMATION__FIELD_CONTENT,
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
        entity: DbCatalogProductInformation,
    ): List<DbCatalogTranslation> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, "product_information")
            addEq(entityMappings.entityColumnName, "field_content")
            addEqIdentifier(translation, LocalizableEntityId(entity.id))
            addEq(translation.source, TranslationSource.USER)
        }.list()
    }
}
