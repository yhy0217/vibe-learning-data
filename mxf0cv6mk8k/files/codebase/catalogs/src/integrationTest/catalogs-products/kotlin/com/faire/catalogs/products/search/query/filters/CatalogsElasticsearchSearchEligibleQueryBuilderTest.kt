package com.faire.catalogs.products.search.query.filters

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchSearchEligibleQueryBuilder
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchSearchEligibleQueryBuilder.Companion.TOTAL_COUNT_AGGREGATION_NAME
import com.faire.catalogs.products.search.query.filters.service.fieldName
import com.faire.catalogs.products.search.query.filters.service.fieldValue
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.vendor.elastic.elasticsearch.aggregations.FilterElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.queries.Clause
import com.faire.vendor.elastic.elasticsearch.queries.Condition
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchSearchEligibleQueryBuilderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var queryBuilder: CatalogsElasticsearchSearchEligibleQueryBuilder

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `build with default filters returns base and published query`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val filterClauses = collectFilterQueries(result.queryUnits)
        assertThat(filterClauses).hasSize(2)

        val conditions = collectConditions(result.queryUnits)
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.BRAND_TOKEN &&
                condition.fieldValue == brandToken.id
        }
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "PUBLISHED"
        }
    }

    @Test
    fun `build with preorder ONLY filter adds preorderable EQ true`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = null,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.PREORDERABLE &&
                condition.fieldValue == true
        }
    }

    @Test
    fun `build with preorder EXCEPT filter adds preorderable EQ false`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.EXCEPT,
            shippingWindow = null,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.PREORDERABLE &&
                condition.fieldValue == false
        }
    }

    @Test
    fun `build with preorder ALL filter adds no preorderable condition`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.PREORDERABLE
        }
    }

    @Test
    fun `build with excludeNotForSaleProducts adds state EQ FOR_SALE`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.STATE &&
                condition.fieldValue == "FOR_SALE"
        }
    }

    @Test
    fun `build with returnUnselectableProducts skips selectability filters`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = null,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = true,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.STATE
        }
        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.PREORDERABLE
        }
    }

    @Test
    fun `build with text search query creates should clauses for name and SKU`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "test query",
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val searchQuery = collectFilterQueries(result.queryUnits)
            .asSequence()
            .map { it.queryBuilder }
            .firstOrNull { it.queryUnits.any { unit -> unit is Clause.Should } }

        assertThat(searchQuery).isNotNull()
        val shouldClauses = searchQuery!!.queryUnits.filterIsInstance<Clause.Should>()
        assertThat(shouldClauses).hasSize(2)

        assertThat(collectNameWildcardPatternsUnderFilters(shouldClauses))
            .containsExactlyInAnyOrder("*test*", "*query*")
        assertThat(collectSkuWildcardPatterns(shouldClauses))
            .containsExactly("*test query*")
    }

    @Test
    fun `build with multi-word query ANDs per-token name wildcards`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "Nylon Hair Ties Small",
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val searchQuery = collectFilterQueries(result.queryUnits)
            .asSequence()
            .map { it.queryBuilder }
            .firstOrNull { it.queryUnits.any { unit -> unit is Clause.Should } }

        assertThat(searchQuery).isNotNull()
        val shouldClauses = searchQuery!!.queryUnits.filterIsInstance<Clause.Should>()
        assertThat(shouldClauses).hasSize(2)

        val nameShould = findNameShouldClause(shouldClauses)
        assertThat(nameShould.queryBuilders.single().queryUnits).isNotEmpty()
        assertThat(nameShould.queryBuilders.single().queryUnits).allMatch { it is Clause.FilterQuery }

        assertThat(collectNameWildcardPatternsUnderFilters(shouldClauses))
            .containsExactlyInAnyOrder("*Nylon*", "*Hair*", "*Ties*", "*Small*")
        assertThat(collectSkuWildcardPatterns(shouldClauses))
            .containsExactly("*Nylon Hair Ties Small*")
    }

    @Test
    fun `build with leading and trailing whitespace trims query before matching`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "  Nylon  ",
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val searchQuery = collectFilterQueries(result.queryUnits)
            .asSequence()
            .map { it.queryBuilder }
            .firstOrNull { it.queryUnits.any { unit -> unit is Clause.Should } }

        assertThat(searchQuery).isNotNull()
        val shouldClauses = searchQuery!!.queryUnits.filterIsInstance<Clause.Should>()
        val wildcardConditions = collectWildcardConditions(shouldClauses)

        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.NAME_WILDCARD &&
                condition.wildcardPattern == "*Nylon*"
        }
        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.OPTION_SKU_WILDCARD &&
                condition.wildcardPattern == "*Nylon*"
        }
    }

    @Test
    fun `build with blank query skips text search filter`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "   ",
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val searchQuery = collectFilterQueries(result.queryUnits)
            .asSequence()
            .map { it.queryBuilder }
            .firstOrNull { it.queryUnits.any { unit -> unit is Clause.Should } }

        assertThat(searchQuery).isNull()
    }

    @Test
    fun `build with prefixMatchSkuOnly creates should on NAME_WILDCARD contains and OPTION_SKU_WILDCARD prefix`() {
        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "SKU-001",
            prefixMatchSkuOnly = true,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val searchQuery = collectFilterQueries(result.queryUnits)
            .asSequence()
            .map { it.queryBuilder }
            .firstOrNull { it.queryUnits.any { unit -> unit is Clause.Should } }

        assertThat(searchQuery).isNotNull()
        val shouldClauses = searchQuery!!.queryUnits.filterIsInstance<Clause.Should>()
        assertThat(shouldClauses).hasSize(2)

        val wildcardConditions = collectWildcardConditions(shouldClauses)

        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.NAME_WILDCARD &&
                condition.wildcardPattern == "*SKU-001*"
        }
        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.OPTION_SKU_WILDCARD &&
                condition.wildcardPattern == "SKU-001*"
        }
    }

    @Test
    fun `build with excludeOpenSizingProducts keeps only perStyleMinOrderQuantity=0 products`() {
        val searchFilter = ProductSearchFilter(
            excludeOpenSizingProducts = true,
            excludeCustomizableProducts = false,
            brandProductTagTokens = listOf(),
            excludeProductBasedCollectionTokens = listOf(),
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )

        val equalConditions = collectConditions(result.queryUnits).filterIsInstance<Condition.Equal>()

        assertThat(equalConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.PER_STYLE_MIN_ORDER_QUANTITY &&
                condition.fieldValue == 0L
        }
    }

    @Test
    fun `build with excludeCustomizableProducts adds mustNot for hasActiveCustomizations`() {
        val searchFilter = ProductSearchFilter(
            excludeOpenSizingProducts = false,
            excludeCustomizableProducts = true,
            brandProductTagTokens = listOf(),
            excludeProductBasedCollectionTokens = listOf(),
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )

        val notEqualConditions = collectConditions(result.queryUnits).filterIsInstance<Condition.NotEqual>()

        assertThat(notEqualConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.HAS_ACTIVE_CUSTOMIZATIONS &&
                condition.fieldValue == true
        }
    }

    @Test
    fun `build with excludeProductBasedCollectionTokens adds mustNot for collection tokens`() {
        val collectionToken1 = Token.generate<PRODUCT_BASED_COLLECTION>()
        val collectionToken2 = Token.generate<PRODUCT_BASED_COLLECTION>()
        val searchFilter = ProductSearchFilter(
            excludeOpenSizingProducts = false,
            excludeCustomizableProducts = false,
            brandProductTagTokens = listOf(),
            excludeProductBasedCollectionTokens = listOf(collectionToken1, collectionToken2),
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )

        val notInConditions = collectConditions(result.queryUnits).filterIsInstance<Condition.NotIn>()

        assertThat(notInConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.PRODUCT_BASED_COLLECTION_TOKENS &&
                condition.fieldValues.toSet() == setOf(collectionToken1.id, collectionToken2.id)
        }
    }

    @Test
    fun `build with brandProductTagTokens adds addIn filter`() {
        val tagToken = Token.generate<BRAND_PRODUCT_TAG>()
        val searchFilter = ProductSearchFilter(
            excludeOpenSizingProducts = false,
            excludeCustomizableProducts = false,
            brandProductTagTokens = listOf(tagToken),
            excludeProductBasedCollectionTokens = listOf(),
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.BRAND_PRODUCT_TAGS &&
                condition.fieldValue == tagToken.id
        }
    }

    @Test
    fun `build with all filters active combines all conditions`() {
        val collectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
        val tagToken = Token.generate<BRAND_PRODUCT_TAG>()
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = null,
        )
        val searchFilter = ProductSearchFilter(
            excludeOpenSizingProducts = true,
            excludeCustomizableProducts = true,
            brandProductTagTokens = listOf(tagToken),
            excludeProductBasedCollectionTokens = listOf(collectionToken),
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = "shoes",
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )

        val filterClauses = collectFilterQueries(result.queryUnits)
        // base, published, selectability (FOR_SALE+preorder bundled), text-search, open-sizing, customization, collection, tag
        assertThat(filterClauses).hasSize(8)
    }

    @Test
    fun `build with shipping window adds option ship date and duration filters when returnUnselectableProducts is false`() {
        val window = ShippingWindow(
            start = DateTime(2025, 6, 1, 0, 0, DateTimeZone.UTC),
            durationDays = 7,
        )
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = window,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_DATE &&
                condition.fieldValue == window.start.millis
        }
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS &&
                condition.fieldValue == window.durationDays.toLong()
        }
    }

    @Test
    fun `build with shipping window does NOT add ship date filter when returnUnselectableProducts is true`() {
        val window = ShippingWindow(
            start = DateTime(2025, 6, 1, 0, 0, DateTimeZone.UTC),
            durationDays = 7,
        )
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = window,
        )

        val result = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = true,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_DATE
        }
        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS
        }
    }

    @Test
    fun `buildSelectabilityFilterQuery returns null when no selectability conditions apply`() {
        val result = queryBuilder.buildSelectabilityFilterQuery(ProductSelectabilityFilter.DEFAULT)
        assertThat(result).isNull()
    }

    @Test
    fun `buildSelectabilityFilterQuery encodes shipping window conditions`() {
        val window = ShippingWindow(
            start = DateTime(2025, 6, 1, 0, 0, DateTimeZone.UTC),
            durationDays = 7,
        )
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = window,
        )

        val result = queryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

        requireNotNull(result)
        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_DATE &&
                condition.fieldValue == window.start.millis
        }
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS &&
                condition.fieldValue == window.durationDays.toLong()
        }
    }

    @Test
    fun `buildSelectabilityFilterQuery with preorder ONLY encodes preorderable EQ true`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = null,
        )

        val result = queryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

        requireNotNull(result)
        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.PREORDERABLE &&
                condition.fieldValue == true
        }
    }

    @Test
    fun `buildSelectabilityFilterQuery with preorder EXCEPT encodes preorderable EQ false`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.EXCEPT,
            shippingWindow = null,
        )

        val result = queryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

        requireNotNull(result)
        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.PREORDERABLE &&
                condition.fieldValue == false
        }
    }

    @Test
    fun `buildSelectabilityFilterQuery with excludeNotForSaleProducts encodes state EQ FOR_SALE`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        )

        val result = queryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

        requireNotNull(result)
        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.STATE &&
                condition.fieldValue == "FOR_SALE"
        }
    }

    @Test
    fun `buildSelectabilityFilterQuery with all conditions returns non-null with all encoded`() {
        val window = ShippingWindow(
            start = DateTime(2025, 6, 1, 0, 0, DateTimeZone.UTC),
            durationDays = 7,
        )
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = window,
        )

        val result = queryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

        requireNotNull(result)
        val conditions = collectConditions(result.queryUnits)

        assertThat(conditions).anyMatch { it is Condition.Equal && it.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_DATE }
        assertThat(conditions).anyMatch { it is Condition.Equal && it.fieldName == IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS }
        assertThat(conditions).anyMatch { it is Condition.Equal && it.fieldName == IndexedProduct.STATE && it.fieldValue == "FOR_SALE" }
        assertThat(conditions).anyMatch { it is Condition.Equal && it.fieldName == IndexedProduct.PREORDERABLE && it.fieldValue == true }
    }

    private fun collectFilterQueries(queryUnits: List<*>): List<Clause.FilterQuery> = queryUnits
        .asSequence()
        .filterIsInstance<Clause.FilterQuery>()
        .toList()

    /** Recursively collects all [Condition] instances from nested [Clause.FilterQuery] wrappers. */
    private fun collectConditions(queryUnits: List<*>): List<Condition> = queryUnits
        .asSequence()
        .flatMap { unit ->
            when (unit) {
                is Clause.FilterQuery -> collectConditions(unit.queryBuilder.queryUnits).asSequence()
                is Condition -> sequenceOf(unit)
                else -> emptySequence()
            }
        }
        .toList()

    private fun collectWildcardConditions(shouldClauses: List<Clause.Should>): List<Condition.MatchWildcard> = shouldClauses
        .asSequence()
        .flatMap { it.queryBuilders.asSequence() }
        .flatMap { collectWildcardConditionsFromQueryUnits(it.queryUnits).asSequence() }
        .toList()

    private fun findNameShouldClause(shouldClauses: List<Clause.Should>): Clause.Should {
        return shouldClauses.single { clause ->
            collectWildcardConditionsFromQueryUnits(clause.queryBuilders.flatMap { it.queryUnits })
                .any { it.fieldName == IndexedProduct.NAME_WILDCARD }
        }
    }

    private fun collectNameWildcardPatternsUnderFilters(shouldClauses: List<Clause.Should>): List<String> {
        val nameShould = findNameShouldClause(shouldClauses)
        return nameShould.queryBuilders.single().queryUnits
            .filterIsInstance<Clause.FilterQuery>()
            .flatMap { collectWildcardConditionsFromQueryUnits(it.queryBuilder.queryUnits) }
            .filter { it.fieldName == IndexedProduct.NAME_WILDCARD }
            .map { it.wildcardPattern }
    }

    private fun collectSkuWildcardPatterns(shouldClauses: List<Clause.Should>): List<String> {
        return collectWildcardConditions(shouldClauses)
            .filter { it.fieldName == IndexedProduct.OPTION_SKU_WILDCARD }
            .map { it.wildcardPattern }
    }

    private fun collectWildcardConditionsFromQueryUnits(queryUnits: List<*>): List<Condition.MatchWildcard> = queryUnits
        .asSequence()
        .flatMap { unit ->
            when (unit) {
                is Condition.MatchWildcard -> sequenceOf(unit)
                is Clause.FilterQuery -> collectWildcardConditionsFromQueryUnits(unit.queryBuilder.queryUnits).asSequence()
                is Clause.Should -> unit.queryBuilders.asSequence()
                    .flatMap { collectWildcardConditionsFromQueryUnits(it.queryUnits).asSequence() }
                is Clause.Must -> collectWildcardConditionsFromQueryUnits(unit.queryBuilder.queryUnits).asSequence()
                is Clause.MustNot -> unit.queryBuilders.asSequence()
                    .flatMap { collectWildcardConditionsFromQueryUnits(it.queryUnits).asSequence() }
                else -> emptySequence()
            }
        }
        .toList()

    @Test
    fun `buildTotalCountAggregation returns FilterElasticsearchAggregation named total_count`() {
        val innerQuery = queryBuilder.build(
            brandToken = brandToken,
            query = null,
            prefixMatchSkuOnly = false,
            selectabilityFilter = ProductSelectabilityFilter.DEFAULT,
            returnUnselectableProducts = false,
            searchFilter = ProductSearchFilter.DEFAULT,
        )

        val aggregation = queryBuilder.buildTotalCountAggregation(innerQuery)

        assertThat(aggregation).isInstanceOf(FilterElasticsearchAggregation::class.java)
        assertThat(aggregation.name).isEqualTo(TOTAL_COUNT_AGGREGATION_NAME)
    }
}
