package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType.DbLocalizedData
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValueTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType_DbLocalizedDataTable
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.taxonomy.DbTaxonomyAttribute

object TaxonomyTypeQueries :
    EntityWithTokenQueries<DbCatalogTaxonomyType, TAXONOMY_TYPE>(DbCatalogTaxonomyType::class.java) {
    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        token: Token<TAXONOMY_TYPE>,
        localeKey: LocaleKey,
    ): DbLocalizedData? {
        return session.createYawnCriteria(DbCatalogTaxonomyType_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.taxonomyTypeToken, token)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
    }

    fun existsNonDeletedWithToken(session: ReadSession, token: Token<TAXONOMY_TYPE>): Boolean {
        return session.createYawnProjectedCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
            addEq(taxonomyTypes.token, token)
            addEq(taxonomyTypes.deleted, false)
            project(taxonomyTypes.token)
        }.uniqueResult() != null
    }

    fun getTypeByTokenOrNull(session: ReadSession, token: Token<TAXONOMY_TYPE>): DbCatalogTaxonomyType? {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
            addEq(taxonomyTypes.token, token)
            addEq(taxonomyTypes.deleted, false)
        }.uniqueResult()
    }

    // TODO FD-256819: Add index and remove `withoutIndexChecking`
    fun getTypeByNameOrNull(session: ReadSession, name: String, localeKey: LocaleKey): DbCatalogTaxonomyType? {
        return session.withoutIndexChecking {
            createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
                val localizedData = join(taxonomyTypes.localizedData)
                val nameTranslations = join(localizedData.nameTranslation)
                val translatedStrings = join(nameTranslations.translatedString)
                addEq(translatedStrings.text, name)
                addEq(nameTranslations.localeKey, localeKey)
                addEq(taxonomyTypes.deleted, false)
            }.maxBy { id }
        }
    }

    fun getTypeByEnglishNameOrNull(session: ReadSession, name: String): DbCatalogTaxonomyType? {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypeTable ->
            addEq(taxonomyTypeTable.name, name)
            addEq(taxonomyTypeTable.deleted, false)
        }
            .maxBy { id }
    }

    fun getNonDeletedTypes(session: ReadSession, tokens: Collection<Token<TAXONOMY_TYPE>>): Set<DbCatalogTaxonomyType> {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
            addIn(taxonomyTypes.token, tokens)
            addEq(taxonomyTypes.deleted, false)
        }.set()
    }

    // INNER join on `taxonomyAttributeValue` drops free-form mappings (null value FK), matching
    // the established matching path. Free-form attributes that do have a value FK still flow through.
    fun getBrandSourcedTypeAttributeValues(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): List<DbCatalogTaxonomyTypeAttributeValue> {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable) { typeAttributeValues ->
            val taxonomyType = join(typeAttributeValues.taxonomyType)
            val taxonomyAttributes = join(typeAttributeValues.taxonomyAttribute)
            join(typeAttributeValues.taxonomyAttributeValue)
            addEq(taxonomyType.deleted, false)
            addIn(taxonomyAttributes.dataSource, DbTaxonomyAttribute.BRAND_SOURCED_DATA_SOURCES)
            addEq(typeAttributeValues.taxonomyTypeToken, taxonomyTypeToken)
            addEq(typeAttributeValues.deleted, false)
        }.list()
    }
}
