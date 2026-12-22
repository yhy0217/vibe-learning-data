package com.faire.catalogs.localization.backfill

import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.TranslationSource
import com.faire.localization.addInIdentifiers
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.translator.client.backfill.AbstractRetranslateBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Backfill to retranslate translations for catalogs. See [AbstractRetranslateBackfill] for more details.
 *
 * This backfill can retranslate only translations referencing localizable entities using ids, but catalogs also
 * supports token references to localizable entities. If you need to retranslate translations referencing localizable
 * entities using tokens, you'll need to run a separate backfill to fill the localizable entity ids in the translations
 * before running this backfill.
 *
 * TODO(FD-220883): reference the backfill to fill localizable entity ids in translations after it is implemented.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogsRetranslateBackfill @Inject constructor() : AbstractRetranslateBackfill<DbCatalogTranslation>() {
    override fun provideCriteriaForTranslationsBackfill(
        session: ReadSession,
        tableName: String,
        text: String?,
        localeId: String?,
        entityIdentifiers: List<LocalizableEntityIdentifier>?,
    ): EntityYawnQueryBuilder<DbCatalogTranslation, *> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, tableName)
            addIn(translation.source, TranslationSource.MACHINE_TRANSLATION_SOURCES)
            if (text != null) {
                val translatedStrings = join(translation.translatedString)
                addILike(translatedStrings.text, "%$text%")
            }
            if (localeId != null) {
                addEq(translation.localeKey, LocaleKey.parse(localeId))
            }
            if (entityIdentifiers != null) {
                addInIdentifiers(translation, entityIdentifiers)
            }
        }
    }
}
