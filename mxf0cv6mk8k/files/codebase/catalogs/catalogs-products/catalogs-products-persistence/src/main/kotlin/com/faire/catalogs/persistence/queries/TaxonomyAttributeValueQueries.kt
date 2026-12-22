package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue_DbLocalizedDataTable
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import org.hibernate.sql.JoinType

object TaxonomyAttributeValueQueries :
    EntityWithTokenQueries<DbCatalogTaxonomyAttributeValue, TAXONOMY_ATTRIBUTE_VALUE>(
        DbCatalogTaxonomyAttributeValue::class.java,
    ) {
    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        token: Token<TAXONOMY_ATTRIBUTE_VALUE>,
        localeKey: LocaleKey,
    ): DbCatalogTaxonomyAttributeValue.DbLocalizedData? {
        return session.createYawnCriteria(DbCatalogTaxonomyAttributeValue_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.taxonomyAttributeValueToken, token)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
    }

    // Joins through translations + translated_strings so callers don't trigger the per-value
    // lazy chain to resolve localized `value_`.
    fun getTranslatedValueTextsByLocaleId(
        session: ReadSession,
        valueTokens: Collection<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
        localeIds: Collection<String>,
    ): Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, Map<String, String>> {
        if (valueTokens.isEmpty() || localeIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogTaxonomyAttributeValue_DbLocalizedDataTable) { ld ->
            val valueTranslation = join(ld.valueTranslation, JoinType.INNER_JOIN)
            val translatedString = join(valueTranslation.translatedString, JoinType.INNER_JOIN)
            addIn(ld.taxonomyAttributeValueToken, valueTokens)
            addIn(ld.localeId, localeIds)
            project(
                TaxonomyAttributeValueQueries_ValueLocaleTextProjection.create(
                    valueToken = ld.taxonomyAttributeValueToken,
                    localeId = ld.localeId,
                    text = translatedString.text,
                ),
            )
        }.list()
            .groupBy { it.valueToken }
            .mapValues { (_, rows) -> rows.associate { it.localeId to it.text } }
    }

    @YawnProjection
    internal data class ValueLocaleText(
        val valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
        val localeId: String,
        val text: String,
    )
}
