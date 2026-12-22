package com.faire.catalogs.persistence.translations.queries

import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedStringTable
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationEntityMappingTable
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.common.Token
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.localization.addEqIdentifier
import com.faire.localization.addInIdentifiers
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.translator.client.util.FieldIdentifier

private const val ENTITY_ID_UNIQUE_KEY_INDEX_HINT =
    "FORCE_INDEX=unq__localizable_entity_id__entity_mapping_id__locale_id"
private const val ENTITY_TOKEN_UNIQUE_KEY_INDEX_HINT =
    "FORCE_INDEX=unq__localizable_entity_token__entity_mapping_id__locale_id"

internal object CatalogTranslationQueries : EntityQueries<DbCatalogTranslation>(DbCatalogTranslation::class.java) {
    fun getSource(session: ReadSession, dbTranslation: DbCatalogTranslation): DbCatalogTranslation? {
        require(dbTranslation.source != TranslationSource.USER)
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, dbTranslation.localizableEntityTableName)
            addEq(entityMappings.entityColumnName, dbTranslation.localizableEntityColumnName)
            addEqIdentifier(translation, dbTranslation.localizableEntityIdentifier)
            addEq(translation.source, TranslationSource.USER)
        }.uniqueResult()
    }

    /*
     * Returns translations of [dbTranslation]'s text that other entities already have in [targetLocaleKeys], found by
     * sampling up to [maxCandidates] entities whose source text is identical. Sampling several rather than one matters
     * because a candidate only helps if it is itself translated into the locale being requested, which for a recently
     * launched locale is far from guaranteed: with a single candidate the hit rate is capped by that locale's coverage
     * of the whole table, including entities that have since been unpublished and so were never translated into it.
     */
    fun getReusableTranslations(
        session: ReadSession,
        dbTranslation: DbCatalogTranslation,
        maxCandidates: Int,
        targetLocaleKeys: Set<LocaleKey>,
    ): List<DbCatalogTranslation> {
        require(dbTranslation.source == TranslationSource.USER)
        if (targetLocaleKeys.isEmpty()) return listOf()

        // Look up the joined rows separately, since CRDB seems to otherwise pick a bad query plan that requires it to
        // scan through millions of rows of translations with the same translated string id looking for one with the
        // appropriate entity mapping id.
        val dbTranslatedStringId = session.createYawnProjectedCriteria(DbCatalogTranslatedStringTable) { translatedString ->
            addEq(translatedString.textHash, DbCatalogTranslatedString.hashText(dbTranslation.text))
            project(translatedString.id)
        }.uniqueResult() ?: return listOf()

        val dbEntityMappingId = session.createYawnProjectedCriteria(DbCatalogTranslationEntityMappingTable) { entityMapping ->
            addEq(entityMapping.entityTableName, dbTranslation.localizableEntityTableName)
            addEq(entityMapping.entityColumnName, dbTranslation.localizableEntityColumnName)
            project(entityMapping.id)
        }.uniqueResult() ?: return listOf()

        val candidates = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            addEq(translation.translatedString, dbTranslatedStringId)
            addEq(translation.localeKey, dbTranslation.localeKey)
            addEq(translation.entityMapping, dbEntityMappingId)
            addEq(translation.source, dbTranslation.source)
            addNotEq(translation.id, dbTranslation.id)
        }.maxResults(maxCandidates).list()
        if (candidates.isEmpty()) return listOf()

        val candidateIdentifiers = candidates.map { it.localizableEntityIdentifier }
        val query = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            addEq(translation.entityMapping, dbEntityMappingId)
            addInIdentifiers(translation, candidateIdentifiers)
            addIn(translation.localeKey, targetLocaleKeys)
            addEq(translation.state, Translation.State.TRANSLATED)
            addNotEq(translation.source, TranslationSource.OVERRIDE)
        }

        val uniqueKeyIndexHint = when {
            candidateIdentifiers.all { it is LocalizableEntityId } -> ENTITY_ID_UNIQUE_KEY_INDEX_HINT
            candidateIdentifiers.all { it is LocalizableEntityToken } -> ENTITY_TOKEN_UNIQUE_KEY_INDEX_HINT
            else -> null
        }
        return (uniqueKeyIndexHint?.let { query.addQueryHint(it) } ?: query).list()
    }

    fun getSiblings(
        session: ReadSession,
        dbTranslation: DbCatalogTranslation,
        excludeOverrides: Boolean = true,
    ): List<DbCatalogTranslation> {
        // API contract is that this will be called only with user translations
        require(dbTranslation.source == TranslationSource.USER)

        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, dbTranslation.localizableEntityTableName)
            addEq(entityMappings.entityColumnName, dbTranslation.localizableEntityColumnName)
            addEqIdentifier(translation, dbTranslation.localizableEntityIdentifier)
            if (excludeOverrides) {
                addNotEq(translation.source, TranslationSource.OVERRIDE)
            }
            addNotEq(translation.id, dbTranslation.id)
        }.list()
    }

    fun singleOrNullByFieldIdentifierAndLocale(
        session: ReadSession,
        fieldIdentifier: FieldIdentifier,
        localeKey: LocaleKey,
    ): DbCatalogTranslation? {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, fieldIdentifier.localizableEntityTableName)
            addEq(entityMappings.entityColumnName, fieldIdentifier.localizableEntityColumnName)
            addEqIdentifier(translation, fieldIdentifier.localizableEntityIdentifier)
            addEq(translation.localeKey, localeKey)
        }.uniqueResult()
    }

    @Suppress("DoNotUseNativeQueries")
    fun setLocalizableEntityIdentifier(
        session: WriteSession,
        localizableEntityId: Long?,
        localizableEntityToken: Token<*>?,
        id: Id<DbCatalogTranslation>,
    ) {
        session.hibernateSession().createNativeQuery(
            """
          UPDATE translations
          SET localizable_entity_id = :localizableEntityId, localizable_entity_token = :localizableEntityToken
          WHERE id = :id
            """.trimIndent(),
        )
            .setParameter("localizableEntityId", localizableEntityId)
            .setParameter("localizableEntityToken", localizableEntityToken)
            .setParameter("id", id)
            .executeUpdate()
    }
}
