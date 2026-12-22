package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValueTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute_DbLocalizedDataTable
import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.TaxonomyAttribute
import com.faire.yawn.project.YawnProjection
import org.hibernate.sql.JoinType
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN

object TaxonomyAttributeQueries : EntityWithTokenQueries<DbCatalogTaxonomyAttribute, TAXONOMY_ATTRIBUTE>(
    DbCatalogTaxonomyAttribute::class.java,
) {
    /**
     * Loads the non-deleted attributes with the given slugs, eagerly fetching each attribute's
     * active values ([DbCatalogTaxonomyAttribute.taxonomyAttributeValues]) in the same query.
     * Backs the requirable-attributes allowlist lookup for the Upmarket+ retailer product
     * requirements page, where slugs are the stable identifiers stored in configuration.
     */
    fun findActiveBySlugs(
        session: ReadSession,
        slugs: Collection<Slug<TaxonomyAttribute>>,
    ): Set<DbCatalogTaxonomyAttribute> {
        return session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { attributes ->
            addIn(attributes.slug, slugs)
            addEq(attributes.deleted, false)
            join(attributes.taxonomyAttributeValues, joinType = LEFT_OUTER_JOIN)
        }.set()
    }

    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        token: Token<TAXONOMY_ATTRIBUTE>,
        localeKey: LocaleKey,
    ): DbCatalogTaxonomyAttribute.DbLocalizedData? {
        return session.createYawnCriteria(DbCatalogTaxonomyAttribute_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.taxonomyAttributeToken, token)
            addEq(localizedData.localeId, localeKey.toLocaleId())
        }.uniqueResult()
    }

    fun getAttributeValuesByToken(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
    ): List<DbCatalogTaxonomyAttributeValue> {
        return session.createYawnCriteria(DbCatalogTaxonomyAttributeValueTable) { attributeValues ->
            addIn(attributeValues.token, tokens)
            addEq(attributeValues.deleted, false)
        }.list()
    }

    fun getAttributesByToken(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE>>,
        eagerLoadAttributeValues: Boolean = false,
    ): Set<DbCatalogTaxonomyAttribute> {
        return session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { attributes ->
            addIn(attributes.token, tokens)
            addEq(attributes.deleted, false)

            // Eager-load taxonomyAttributeValues collection if requested
            if (eagerLoadAttributeValues) {
                join(attributes.taxonomyAttributeValues, joinType = LEFT_OUTER_JOIN)
            }
        }.set()
    }

    // Joins through translations + translated_strings so callers don't trigger the per-attribute
    // lazy chain to resolve localized `name`.
    fun getTranslatedAttributeNamesByLocaleId(
        session: ReadSession,
        attributeTokens: Collection<Token<TAXONOMY_ATTRIBUTE>>,
        localeIds: Collection<String>,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, Map<String, String>> {
        if (attributeTokens.isEmpty() || localeIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogTaxonomyAttribute_DbLocalizedDataTable) { ld ->
            val nameTranslation = join(ld.nameTranslation, JoinType.INNER_JOIN)
            val translatedString = join(nameTranslation.translatedString, JoinType.INNER_JOIN)
            addIn(ld.taxonomyAttributeToken, attributeTokens)
            addIn(ld.localeId, localeIds)
            project(
                TaxonomyAttributeQueries_AttributeLocaleNameProjection.create(
                    attributeToken = ld.taxonomyAttributeToken,
                    localeId = ld.localeId,
                    text = translatedString.text,
                ),
            )
        }.list()
            .groupBy { it.attributeToken }
            .mapValues { (_, rows) -> rows.associate { it.localeId to it.text } }
    }

    @YawnProjection
    internal data class AttributeLocaleName(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val localeId: String,
        val text: String,
    )
}
