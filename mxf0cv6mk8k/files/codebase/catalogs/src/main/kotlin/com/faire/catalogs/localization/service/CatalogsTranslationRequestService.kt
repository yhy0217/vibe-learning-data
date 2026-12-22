package com.faire.catalogs.localization.service

import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.localization.DbTranslation
import com.faire.localization.TranslationSource
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.translator.client.machine_translations.TranslationRequestService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsTranslationRequestService @Inject constructor() : TranslationRequestService() {

    override fun findTranslationById(session: ReadSession, id: Id<DbTranslation>): DbTranslation {
        @Suppress("UNCHECKED_CAST")
        return CatalogTranslationQueries.findById(session, id as Id<DbCatalogTranslation>)
    }

    override fun getSiblingTranslations(
        session: ReadSession,
        entity: DbTranslation,
        excludeOverrides: Boolean,
    ): Set<DbTranslation> {
        // API contract is that this will be called only with user translations
        require(entity.source == TranslationSource.USER)
        @Suppress("UNCHECKED_CAST")
        return CatalogTranslationQueries.getSiblings(
            session = session,
            dbTranslation = entity as DbCatalogTranslation,
            excludeOverrides = excludeOverrides,
        ).toSet()
    }

    override fun getSourceTranslation(session: ReadSession, translation: DbTranslation): DbTranslation? {
        return CatalogTranslationQueries.getSource(session, translation as DbCatalogTranslation)
    }
}
