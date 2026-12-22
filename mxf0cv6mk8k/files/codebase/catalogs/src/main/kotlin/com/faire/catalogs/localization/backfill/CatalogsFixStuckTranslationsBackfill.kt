package com.faire.catalogs.localization.backfill

import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State.Companion.UNTRANSLATED_STATES
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.translator.client.backfill.AbstractFixStuckTranslationsBackfill
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Backfill to fix stuck translations for catalogs. See [AbstractFixStuckTranslationsBackfill] for more details.
 */
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
class CatalogsFixStuckTranslationsBackfill @Inject internal constructor() :
    AbstractFixStuckTranslationsBackfill<DbCatalogTranslation>() {
    override fun provideCriteriaForStuckTranslations(
        session: ReadSession,
        includeTableNames: Set<String>,
        excludeTableNames: Set<String>,
        targetLocaleIds: Set<String>,
        cutoff: DateTime,
    ): TypedCriteria<DbCatalogTranslation> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translations ->
            addIn(translations.source, TranslationSource.MACHINE_TRANSLATION_SOURCES)
            addIn(translations.state, UNTRANSLATED_STATES)
            addLe(translations.updatedAt, cutoff)

            if (includeTableNames.isNotEmpty() || excludeTableNames.isNotEmpty()) {
                val entityMappings = join(translations.entityMapping)

                if (includeTableNames.isNotEmpty()) {
                    addIn(entityMappings.entityTableName, includeTableNames)
                }

                if (excludeTableNames.isNotEmpty()) {
                    addNotIn(entityMappings.entityTableName, excludeTableNames)
                }
            }

            if (targetLocaleIds.isNotEmpty()) {
                addIn(translations.localeKey, targetLocaleIds.map { LocaleKey.parse(it) })
            }
        }.asTypedCriteria()
    }
}
