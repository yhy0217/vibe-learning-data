package com.faire.layout.attributes

import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.cache.CaffeineProvider
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategoryTable
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.TaxonomyAttribute
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.search.attributes.FilterableAttributeCategoryCache as BaseFilterableAttributeCategoryCache

/**
 * Cache to get filterable attribute information for given categories in the layout service.
 */
@Singleton
internal class LayoutFilterableAttributeCategoryCache @Inject constructor(
    caffeineProvider: CaffeineProvider,
    private val localizedTaxonomyFetcher: LayoutLocalizedTaxonomyFetcher,
) : BaseFilterableAttributeCategoryCache(caffeineProvider) {
    override fun getAttributeFilterableCategories(
        session: ReadSession,
        categoryPathIdentifiers: Set<String>,
        localeKey: LocaleKey,
        attributeTokensToFilterOut: Set<Token<TAXONOMY_ATTRIBUTE>>?,
    ): List<AttributeFilterableCategory> {
        val projections = session.createYawnProjectedCriteria(
            DbTaxonomyAttributeFilterableCategoryTable,
        ) { filterableCategories ->
            val categoryTreeNodes = join(filterableCategories.categoryTreeNode)
            val attributes = join(filterableCategories.taxonomyAttribute)

            // Apply filters
            addEq(attributes.deleted, false)
            addEq(attributes.isFilterable, true)
            attributeTokensToFilterOut?.let { tokens ->
                addNotIn(attributes.token, tokens)
            }
            addIn(categoryTreeNodes.pathIdentifier, categoryPathIdentifiers)
            addEq(filterableCategories.deleted, false)

            // Order by sequence
            orderAsc(filterableCategories.sequence)

            // Project the required fields
            project(
                LayoutFilterableAttributeCategoryCache_FilterableAttributeCategoryProjection.create(
                    attributeToken = attributes.token,
                    attributeName = attributes.name,
                    attributeSlug = attributes.slug,
                    categoryPathIdentifier = categoryTreeNodes.pathIdentifier,
                ),
            )
        }.list()

        // Convert projections to AttributeFilterableCategory
        return projections.map { projection ->
            AttributeFilterableCategory(
                attributeToken = projection.attributeToken,
                attributeName = projection.attributeName,
                categoryPathIdentifier = projection.categoryPathIdentifier,
                attributeSlug = projection.attributeSlug,
            )
        }
    }

    override fun getLocalizedAttributeAndValues(
        session: ReadSession,
        attributeTokens: Set<Token<TAXONOMY_ATTRIBUTE>>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, LocalizedAttributeAndValues> {
        val attributes = TaxonomyQueries.getAttributesByToken(
            session = session,
            tokens = attributeTokens,
            eagerLoadAttributeValues = true,
        )
        val dynamoTexts = localizedTaxonomyFetcher.fetchDynamoAttributeAndValueTexts(session, attributes, localeKey)
        return attributes.associate { attribute ->
            attribute.token to LocalizedAttributeAndValues(
                localizedAttribute = dynamoTexts.namesByAttributeToken[attribute.token]
                    ?: attribute.getDataForLocale(localeKey)?.name,
                localizedAttributeValues = attribute.taxonomyAttributeValues.associate { dbAttributeValue ->
                    val localizedValue = dynamoTexts.valuesByValueToken[dbAttributeValue.token]
                        ?: dbAttributeValue.getDataForLocale(localeKey)?.value
                    dbAttributeValue.value to localizedValue
                },
            )
        }
    }

    override fun getLocalizedAttributeAndValuesBySlugs(
        session: ReadSession,
        attributeTokens: Set<Token<TAXONOMY_ATTRIBUTE>>,
        localeKey: LocaleKey,
    ): Map<Slug<TaxonomyAttribute>, LocalizedAttributeAndValuesBySlug> {
        val attributes = TaxonomyQueries.getAttributesByToken(
            session = session,
            tokens = attributeTokens,
            eagerLoadAttributeValues = true,
        )
        val dynamoTexts = localizedTaxonomyFetcher.fetchDynamoAttributeAndValueTexts(session, attributes, localeKey)
        return attributes.associate { attribute ->
            attribute.slug to LocalizedAttributeAndValuesBySlug(
                localizedAttribute = dynamoTexts.namesByAttributeToken[attribute.token]
                    ?: attribute.getDataForLocale(localeKey)?.name
                    ?: attribute.name,
                localizedAttributeValues = attribute.taxonomyAttributeValues
                    .associate { dbAttributeValue ->
                        val localizedValue = dynamoTexts.valuesByValueToken[dbAttributeValue.token]
                            ?: dbAttributeValue.getDataForLocale(localeKey)?.value
                            ?: dbAttributeValue.value
                        dbAttributeValue.slug to localizedValue
                    },
            )
        }
    }

    /**
     * Projection for filterable attribute category data.
     */
    @YawnProjection
    data class FilterableAttributeCategory(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val attributeName: String,
        val attributeSlug: Slug<TaxonomyAttribute>,
        val categoryPathIdentifier: String,
    )
}
