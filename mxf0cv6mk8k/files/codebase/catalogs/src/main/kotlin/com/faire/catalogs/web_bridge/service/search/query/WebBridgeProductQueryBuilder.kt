package com.faire.catalogs.web_bridge.service.search.query

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import com.faire.vendor.elastic.elasticsearch.sorting.FieldElasticsearchSortOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Query builder for searching web bridge products in Elasticsearch.
 *
 * Provides methods for building common filter patterns and sort options
 * for the web bridge products index.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductQueryBuilder @Inject constructor(
    private val queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
) {
    /**
     * Builds the base query filtering by brand token.
     * All queries should include this filter.
     *
     * @param brandToken The brand token to filter by
     * @return An ElasticsearchQueryBuilder with the brand filter
     */
    fun buildBaseQuery(brandToken: Token<BRAND>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.BRAND_TOKEN,
            fieldValue = brandToken.id,
        )
    }

    /**
     * Builds a complete query for web bridge products with common filters.
     *
     * @param brandToken The brand token to filter by
     * @param filters Optional filters to apply
     * @return An ElasticsearchQueryBuilder with all filters applied
     */
    fun build(
        brandToken: Token<BRAND>,
        filters: WebBridgeProductFilters = WebBridgeProductFilters(),
    ): ElasticsearchQueryBuilder {
        val queryBuilders = mutableListOf<ElasticsearchQueryBuilder>(
            buildBaseQuery(brandToken),
        )

        if (!filters.includeSkipped) {
            queryBuilders.add(buildNotSkippedFilter())
        }

        if (!filters.includeNonVisible) {
            queryBuilders.add(buildVisibleFilter())
        }

        if (filters.canonicalCrawlToken != null) {
            queryBuilders.add(buildCanonicalCrawlTokenFilter(filters.canonicalCrawlToken))
        }

        if (!filters.categories.isNullOrEmpty()) {
            queryBuilders.add(buildCategoriesFilter(filters.categories))
        }

        if (!filters.query.isNullOrEmpty()) {
            queryBuilders.add(buildTextSearchFilter(filters.query))
        }

        if (!filters.pageToken.isNullOrEmpty()) {
            queryBuilders.add(buildPageTokenFilter(filters.pageToken))
        }

        if (!filters.pageTokens.isNullOrEmpty()) {
            queryBuilders.add(buildPageTokensFilter(filters.pageTokens))
        }

        if (!filters.pageOptionTokens.isNullOrEmpty()) {
            queryBuilders.add(buildPageOptionTokensFilter(filters.pageOptionTokens))
        }

        if (!filters.faireProductOptionTokens.isNullOrEmpty()) {
            queryBuilders.add(buildFaireProductOptionTokensFilter(filters.faireProductOptionTokens))
        }

        if (filters.entityResolutionCreatedAtMin != null) {
            queryBuilders.add(buildEntityResolutionCreatedAtFilter(filters.entityResolutionCreatedAtMin))
        }

        if (filters.onFaire != null) {
            queryBuilders.add(buildOnFaireFilter(filters.onFaire))
        }

        if (!filters.relevancePriorities.isNullOrEmpty()) {
            queryBuilders.add(buildRelevancePrioritiesFilter(filters.relevancePriorities))
        }

        if (!filters.relevanceClusters.isNullOrEmpty()) {
            queryBuilders.add(buildRelevanceClustersFilter(filters.relevanceClusters))
        }

        if (!filters.runToken.isNullOrEmpty()) {
            queryBuilders.add(buildRunTokenFilter(filters.runToken))
        }

        if (filters.inStock != null) {
            queryBuilders.add(buildInStockFilter(filters.inStock))
        }

        return queryBuilders.fold(queryBuilderFactory.create()) { queryBuilder, newQueryBuilder ->
            queryBuilder.filter(newQueryBuilder)
        }
    }

    /**
     * Builds a filter to exclude skipped products.
     */
    fun buildNotSkippedFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().mustNot(
            queryBuilderFactory.create().addEq(
                fieldName = IndexedWebBridgeProduct.IS_SKIPPED,
                fieldValue = true,
            ),
        )
    }

    /**
     * Builds a filter for visible products. A product is shown only when:
     * - [IndexedWebBridgeProduct.RTL_SHOULD_BE_VISIBLE] is `true`
     * - [IndexedWebBridgeProduct.RTL_IS_FINALIZED] is `true`
     * - [IndexedWebBridgeProduct.RTL_RANKING] is set (any value)
     * - [IndexedWebBridgeProduct.RELEVANCE_PRIORITY] is set (any value)
     *
     * Documents missing any of these fields (null / not indexed) are excluded. The visibility flags
     * mirror the DynamoDB-based filter semantics in `WebBridgeProductFilter.shouldBeShownOnRTL`; the
     * existence checks on ranking and priority guarantee we never surface products without parser-
     * assigned ordering signals.
     */
    fun buildVisibleFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create()
            .addEq(IndexedWebBridgeProduct.RTL_SHOULD_BE_VISIBLE, true)
            .addEq(IndexedWebBridgeProduct.RTL_IS_FINALIZED, true)
            .must(queryBuilderFactory.create().exists(IndexedWebBridgeProduct.RTL_RANKING))
            .must(queryBuilderFactory.create().exists(IndexedWebBridgeProduct.RELEVANCE_PRIORITY))
    }

    /**
     * Builds a filter for canonical crawl token.
     */
    fun buildCanonicalCrawlTokenFilter(canonicalCrawlToken: String): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.CANONICAL_CRAWL_TOKEN,
            fieldValue = canonicalCrawlToken,
        )
    }

    /**
     * Builds a filter for categories.
     */
    fun buildCategoriesFilter(categories: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.CATEGORIES,
            fieldValues = categories,
        )
    }

    /**
     * Builds a text search filter for title, description, and SKU.
     */
    fun buildTextSearchFilter(searchQuery: String): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create()
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedWebBridgeProduct.TITLE_WILDCARD,
                    fieldValue = "*$searchQuery*",
                    caseInsensitive = true,
                ),
            )
            .should(
                queryBuilderFactory.create().match(
                    query = searchQuery,
                    field = IndexedWebBridgeProduct.DESCRIPTION,
                ),
            )
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedWebBridgeProduct.SKU_WILDCARD,
                    fieldValue = "*$searchQuery*",
                    caseInsensitive = true,
                ),
            )
    }

    /**
     * Builds a filter for page token (product identifier).
     */
    fun buildPageTokenFilter(pageToken: String): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.PAGE_TOKEN,
            fieldValue = pageToken,
        )
    }

    /**
     * Builds a filter for multiple page tokens (product identifiers).
     */
    fun buildPageTokensFilter(pageTokens: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.PAGE_TOKEN,
            fieldValues = pageTokens,
        )
    }

    /**
     * Builds a filter for multiple page option tokens.
     */
    fun buildPageOptionTokensFilter(pageOptionTokens: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.TOKEN,
            fieldValues = pageOptionTokens,
        )
    }

    /**
     * Builds a filter for multiple Faire product option tokens (the entity-resolution match written
     * to [IndexedWebBridgeProduct.FAIRE_PRODUCT_OPTION_TOKEN]). Used by the false-OOS in-stock lookup
     * to resolve in-stock state directly by Faire option token, without the page-option-token hop.
     */
    fun buildFaireProductOptionTokensFilter(faireProductOptionTokens: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.FAIRE_PRODUCT_OPTION_TOKEN,
            fieldValues = faireProductOptionTokens,
        )
    }

    /**
     * Builds a filter for entity resolution creation date.
     * Only includes products with entity resolution created at or after the given timestamp.
     * Used to implement age-based filtering (e.g., WEB_BRIDGE_PRODUCT_AGE_THRESHOLD_DAYS).
     */
    fun buildEntityResolutionCreatedAtFilter(minTimestampMillis: Long): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addGte(
            fieldName = IndexedWebBridgeProduct.ENTITY_RESOLUTION_CREATED_AT,
            fieldValue = minTimestampMillis,
        )
    }

    /**
     * Builds a filter on whether the product has a corresponding product on Faire.
     */
    fun buildOnFaireFilter(onFaire: Boolean): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.HAS_SAME_PRODUCT,
            fieldValue = onFaire,
        )
    }

    /**
     * Builds a filter for parser-assigned relevance priority tiers. The values are matched
     * against the enum names since [WebBridgeRelevancePriority] is stored as a keyword.
     */
    fun buildRelevancePrioritiesFilter(
        relevancePriorities: List<WebBridgeRelevancePriority>,
    ): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.RELEVANCE_PRIORITY,
            fieldValues = relevancePriorities.map { it.name },
        )
    }

    /**
     * Builds a filter for parser-assigned relevance cluster identifiers.
     */
    fun buildRelevanceClustersFilter(relevanceClusters: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedWebBridgeProduct.RELEVANCE_CLUSTER,
            fieldValues = relevanceClusters,
        )
    }

    /**
     * Builds a filter for the parser run token.
     */
    fun buildRunTokenFilter(runToken: String): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.RUN_TOKEN,
            fieldValue = runToken,
        )
    }

    /**
     * Builds a filter on the in-stock flag populated by the most recent crawl.
     */
    fun buildInStockFilter(inStock: Boolean): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedWebBridgeProduct.IN_STOCK,
            fieldValue = inStock,
        )
    }

    /**
     * Builds sort options for web bridge products.
     *
     * @param sortBy The sort criteria
     * @return A list of ElasticsearchSortOption
     */
    fun buildSortOptions(sortBy: WebBridgeProductSortBy): List<ElasticsearchSortOption> {
        return when (sortBy) {
            WebBridgeProductSortBy.CONFIDENCE_ASC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.CONFIDENCE_SCORE,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            WebBridgeProductSortBy.CONFIDENCE_DESC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.CONFIDENCE_SCORE,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
            WebBridgeProductSortBy.BEST_SELLER_FIRST -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.BEST_SELLER_OR_NEW_PRODUCT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.CONFIDENCE_SCORE,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            WebBridgeProductSortBy.NEWEST_FIRST -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.ENTITY_RESOLUTION_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
            WebBridgeProductSortBy.TITLE_ASC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.TITLE_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            WebBridgeProductSortBy.TITLE_DESC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.TITLE_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
            WebBridgeProductSortBy.INDEXED_AT_DESC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.INDEXED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
            WebBridgeProductSortBy.RTL_RANKING_ASC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.RTL_RANKING,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            // MOST_RELEVANT sorts by the parser-assigned RTL ranking ascending: lower
            // ranking value = more relevant, so the highest ranking value sorts last.
            // This currently mirrors RTL_RANKING_ASC; both are kept as separate sort
            // options because they're distinct concepts on the FE.
            WebBridgeProductSortBy.MOST_RELEVANT -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.RTL_RANKING,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            WebBridgeProductSortBy.SCRAPED_AT_ASC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.FIRST_SCRAPED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            WebBridgeProductSortBy.SCRAPED_AT_DESC -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.FIRST_SCRAPED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
        }
    }
}

/**
 * Filters for web bridge product queries.
 */
data class WebBridgeProductFilters(
    val canonicalCrawlToken: String? = null,
    val includeSkipped: Boolean = false,
    val includeNonVisible: Boolean = false,
    val categories: List<String>? = null,
    val query: String? = null,
    val pageToken: String? = null,
    val pageTokens: List<String>? = null,
    val pageOptionTokens: List<String>? = null,
    val faireProductOptionTokens: List<String>? = null,
    val entityResolutionCreatedAtMin: Long? = null,
    val onFaire: Boolean? = null,
    val relevancePriorities: List<WebBridgeRelevancePriority>? = null,
    val relevanceClusters: List<String>? = null,
    val runToken: String? = null,
    val inStock: Boolean? = null,
)

/**
 * Sort options for web bridge products.
 */
enum class WebBridgeProductSortBy {
    /** Sort by confidence score ascending (lowest confidence first - most uncertain matches) */
    CONFIDENCE_ASC,

    /** Sort by confidence score descending (highest confidence first) */
    CONFIDENCE_DESC,

    /** Sort by best seller / new product status first, then by confidence */
    BEST_SELLER_FIRST,

    /** Sort by entity resolution creation date descending (newest first) */
    NEWEST_FIRST,

    /** Sort by title alphabetically */
    TITLE_ASC,

    /** Sort by title reverse-alphabetically */
    TITLE_DESC,

    /** Sort by index timestamp descending (most recently indexed first) */
    INDEXED_AT_DESC,

    /** Sort by RTL ranking ascending (highest priority first) */
    RTL_RANKING_ASC,

    /**
     * Sort by parser-assigned relevance priority ascending (lower tier = more relevant),
     * with confidence score descending as the tiebreaker. Documents missing
     * `relevancePriority` are placed last (default ES behavior for ASC).
     */
    MOST_RELEVANT,

    /** Sort by parser `firstScrapedAt` ascending (oldest first). */
    SCRAPED_AT_ASC,

    /** Sort by parser `firstScrapedAt` descending (newest first). */
    SCRAPED_AT_DESC,
}
