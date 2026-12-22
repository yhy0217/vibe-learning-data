package com.faire.catalogs.products.search.query.filters

import com.faire.api.isIllegalStateException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder.Companion.STATE_CATEGORIES
import com.faire.catalogs.products.search.query.filters.service.fieldName
import com.faire.catalogs.products.search.query.filters.service.fieldValue
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.Comparator.ENDS_WITH
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.Comparator.GREATER_THAN
import com.faire.proto.product.BrandProductFilter.Comparator.STARTS_WITH
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.INVENTORY_COUNT
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PRODUCT_NAME
import com.faire.proto.product.BrandProductFilter.Type
import com.faire.proto.product.BrandProductFilter.Type.NUMBER
import com.faire.proto.product.BrandProductFilter.Type.STRING
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.vendor.elastic.elasticsearch.queries.Clause
import com.faire.vendor.elastic.elasticsearch.queries.Condition
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchBrandProductQueryBuilderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandProductQueryBuilder: CatalogsElasticsearchBrandProductQueryBuilder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `build includes brand token filter when empty`() {
        val filters = InternalProductFilters()

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(1)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(2)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }
    }

    @Test
    fun `build with brand token and filters includes both`() {
        val filter = BrandProductFilter(
            productViewColumn = PRODUCT_NAME,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = "test product",
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(filter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(3)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == PRODUCT_NAME.fieldName(EQUAL_TO) &&
                condition.fieldValue == "test product"
        }
    }

    @Test
    fun `build with text search query creates should clause with wildcard queries`() {
        val filters = InternalProductFilters(query = "search term")

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        // First filter should be the brand token filter
        val brandTokenCondition = filterClauses[0].queryBuilder.queryUnits.first() as Condition.Equal
        assertThat(brandTokenCondition.fieldName).isEqualTo(IndexedProduct.BRAND_TOKEN)
        assertThat(brandTokenCondition.fieldValue).isEqualTo(brandToken.id)

        // Second filter should be the bool query with should clauses
        val boolQuery = filterClauses[1].queryBuilder
        val shouldClauses = boolQuery.queryUnits.filterIsInstance<Clause.Should>()
        assertThat(shouldClauses).hasSize(3)

        // Extract the conditions from the should clauses
        val wildcardConditions = shouldClauses.map { it.queryBuilders.first().queryUnits.first() }
            .filterIsInstance<Condition.MatchWildcard>()

        assertThat(wildcardConditions).hasSize(3)

        // Check product name wildcard condition
        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.NAME_WILDCARD &&
                condition.wildcardPattern == "*search term*"
        }

        // Check option name wildcard condition
        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.OPTION_NAME_WILDCARD &&
                condition.wildcardPattern == "*search term*"
        }

        // Check SKU wildcard condition
        assertThat(wildcardConditions).anyMatch { condition ->
            condition.fieldName == IndexedProduct.OPTION_SKU_WILDCARD &&
                condition.wildcardPattern == "*search term*"
        }
    }

    @Test
    fun `build with FULFILLED_BY_FAIRE filter matches single and multi-location Faire strategies`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)

        val conditions = buildFulfilledByConditions("FULFILLED_BY_FAIRE")

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.In &&
                condition.fieldName == IndexedProduct.OPTION_FULFILLMENT_STRATEGY &&
                condition.fieldValues.toSet() == setOf("FULFILLED_BY_FAIRE", "FULFILLED_BY_FAIRE_MULTI_LOCATION")
        }
        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal && condition.fieldName == IndexedProduct.OPTION_FULFILLMENT_STRATEGY
        }
    }

    @Test
    fun `build with FULFILLED_BY_BRAND filter matches only the brand strategy`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)

        val conditions = buildFulfilledByConditions("FULFILLED_BY_BRAND")

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.OPTION_FULFILLMENT_STRATEGY &&
                condition.fieldValue == "FULFILLED_BY_BRAND"
        }
    }

    @Test
    fun `build ignores FULFILLED_BY filters for brands with multi-location FBF enabled`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true)

        listOf("FULFILLED_BY_FAIRE", "FULFILLED_BY_BRAND").forEach { strategy ->
            assertThat(buildFulfilledByConditions(strategy)).noneMatch { condition ->
                (condition is Condition.Equal && condition.fieldName == IndexedProduct.OPTION_FULFILLMENT_STRATEGY) ||
                    (condition is Condition.In && condition.fieldName == IndexedProduct.OPTION_FULFILLMENT_STRATEGY)
            }
        }
    }

    private fun buildFulfilledByConditions(strategy: String): List<Condition> {
        val filter = BrandProductFilter(
            productViewColumn = ProductViewColumn.FULFILLED_BY,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = strategy,
        )

        val result = brandProductQueryBuilder.build(brandToken, InternalProductFilters(brandProductFilters = listOf(filter)))

        return result.queryUnits
            .filterIsInstance<Clause.FilterQuery>()
            .flatMap { it.queryBuilder.queryUnits }
            .filterIsInstance<Condition>()
    }

    @Test
    fun `build with single filter creates appropriate query`() {
        val filter = BrandProductFilter(
            productViewColumn = ProductViewColumn.LISTING_QUALITY_ISSUE,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = "QUANTITY_ISSUE",
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(filter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(3)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == ProductViewColumn.LISTING_QUALITY_ISSUE.fieldName &&
                condition.fieldValue == "QUANTITY_ISSUE"
        }
    }

    @Test
    fun `build with multiple filters combines them with AND`() {
        val productNameFilter = BrandProductFilter(
            productViewColumn = PRODUCT_NAME,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = "test product",
        )

        val inventoryCountFilter = BrandProductFilter(
            productViewColumn = ProductViewColumn.INVENTORY_COUNT,
            comparator = Comparator.GREATER_THAN,
            type = Type.NUMBER,
            intValue = 10,
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(productNameFilter, inventoryCountFilter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(3)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(4)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == PRODUCT_NAME.fieldName(EQUAL_TO) &&
                condition.fieldValue == "test product"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.GreaterThan &&
                condition.fieldName == ProductViewColumn.INVENTORY_COUNT.fieldName &&
                condition.fieldValue == 10L
        }
    }

    @Test
    fun `build with invalid filter throws exception`() {
        val filter = BrandProductFilter(
            productViewColumn = ProductViewColumn.PRODUCT_VIEW_COLUMN_UNKNOWN,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = "test",
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(filter),
        )

        assertThatThrownBy {
            brandProductQueryBuilder.build(brandToken, filters)
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageStartingWith("Unsupported product view column: PRODUCT_VIEW_COLUMN_UNKNOWN")
    }

    @Test
    fun `build with wildcard filters creates appropriate queries`() {
        val startsWithFilter = BrandProductFilter(
            productViewColumn = PRODUCT_NAME,
            comparator = STARTS_WITH,
            type = STRING,
            stringValue = "test1",
        )

        val endsWithFilter = BrandProductFilter(
            productViewColumn = PRODUCT_NAME,
            comparator = ENDS_WITH,
            type = STRING,
            stringValue = "test2",
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(startsWithFilter, endsWithFilter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(3)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(4)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.MatchWildcard &&
                condition.fieldName == PRODUCT_NAME.fieldName(STARTS_WITH) &&
                condition.wildcardPattern == "test1*"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.MatchWildcard &&
                condition.fieldName == PRODUCT_NAME.fieldName(ENDS_WITH) &&
                condition.wildcardPattern == "*test2"
        }
    }

    @Test
    fun `build with web bridge import job token filter includes filter`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val filters = InternalProductFilters(
            webBridgeImportJobTokens = listOf(webBridgeImportJobToken),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(3)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        // addIn optimizes to Equal when there's only one value
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.WEB_BRIDGE_IMPORT_JOB_TOKEN &&
                condition.fieldValue == webBridgeImportJobToken.id
        }
    }

    @Test
    fun `build with web bridge import job token and other filters combines them correctly`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val productNameFilter = BrandProductFilter(
            productViewColumn = PRODUCT_NAME,
            comparator = EQUAL_TO,
            type = STRING,
            stringValue = "test product",
        )

        val filters = InternalProductFilters(
            webBridgeImportJobTokens = listOf(webBridgeImportJobToken),
            brandProductFilters = listOf(productNameFilter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(3)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(4)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        // addIn optimizes to Equal when there's only one value
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.WEB_BRIDGE_IMPORT_JOB_TOKEN &&
                condition.fieldValue == webBridgeImportJobToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == PRODUCT_NAME.fieldName(EQUAL_TO) &&
                condition.fieldValue == "test product"
        }
    }

    @Test
    fun `build with multiple web bridge import job tokens uses In condition`() {
        val webBridgeImportJobToken1 = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val webBridgeImportJobToken2 = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val filters = InternalProductFilters(
            webBridgeImportJobTokens = listOf(webBridgeImportJobToken1, webBridgeImportJobToken2),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(3)

        // With multiple tokens, addIn uses In condition
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.In &&
                condition.fieldName == IndexedProduct.WEB_BRIDGE_IMPORT_JOB_TOKEN &&
                condition.fieldValues.toSet() == setOf(webBridgeImportJobToken1.id, webBridgeImportJobToken2.id)
        }
    }

    @Test
    fun `build with LOW_STOCK state filter emits inventoryStatus, lifecycle, state, allowSalesWhenOutOfStock and preorderable conditions`() {
        val filters = InternalProductFilters(state = StateCategory.LOW_STOCK)

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        with(conditions) {
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.INVENTORY_STATUS &&
                    condition.fieldValue == ProductInventoryStatus.LOW_STOCK.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                    condition.fieldValue == Product.LifecycleState.PUBLISHED.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.STATE &&
                    condition.fieldValue == Product.State.FOR_SALE.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.NotEqual &&
                    condition.fieldName == IndexedProduct.ALLOW_SALES_WHEN_OUT_OF_STOCK &&
                    condition.fieldValue == true
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.PREORDERABLE &&
                    condition.fieldValue == false
            }
        }
    }

    @Test
    fun `build with SELLING_FAST state filter emits isSellingFast, lifecycle and state conditions`() {
        val filters = InternalProductFilters(state = StateCategory.SELLING_FAST)

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        with(conditions) {
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.IS_SELLING_FAST &&
                    condition.fieldValue == true
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                    condition.fieldValue == Product.LifecycleState.PUBLISHED.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.STATE &&
                    condition.fieldValue == Product.State.FOR_SALE.name
            }
        }
    }

    @Test
    fun `build with OUT_OF_STOCK state filter still emits state-driven conditions (regression - kept state-driven on purpose)`() {
        // OUT_OF_STOCK chip is intentionally NOT migrated to signal-driven in
        // FD-348260 (see 2026-06-08-inventory-filter-chip-exclusions-design.md).
        // This test pins the current state-driven query so future edits are
        // intentional, not accidental.
        val filters = InternalProductFilters(state = StateCategory.OUT_OF_STOCK)

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        with(conditions) {
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                    condition.fieldValue == Product.LifecycleState.PUBLISHED.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.STATE &&
                    condition.fieldValue == Product.State.SALES_PAUSED.name
            }
            assertThat(this).anyMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.BACKORDERABLE &&
                    condition.fieldValue == false
            }
            assertThat(this).noneMatch { condition ->
                condition is Condition.Equal &&
                    condition.fieldName == IndexedProduct.INVENTORY_STATUS
            }
        }
    }

    @Test
    fun `build with STATE_CATEGORY_UNKNOWN state filter emits no signal-aware conditions`() {
        // Regression: STATE_CATEGORY_UNKNOWN must continue to map to an empty
        // query builder so it doesn't constrain the result set. Only the base
        // brand-token / SOFT_DELETED conditions should be emitted.
        val filters = InternalProductFilters(state = StateCategory.STATE_CATEGORY_UNKNOWN)

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        assertThat(conditions).hasSize(2)
        assertThat(conditions).noneMatch { condition ->
            condition is Condition.Equal &&
                (
                    condition.fieldName == IndexedProduct.INVENTORY_STATUS ||
                        condition.fieldName == IndexedProduct.IS_SELLING_FAST
                    )
        }
    }

    @Test
    fun `build with INVENTORY_COUNT filter queries totalAvailableQuantity`() {
        val filters = InternalProductFilters(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = INVENTORY_COUNT,
                    comparator = GREATER_THAN,
                    type = NUMBER,
                    intValue = 10,
                ),
            ),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.GreaterThan &&
                condition.fieldName == IndexedProduct.TOTAL_AVAILABLE_QUANTITY
        }
    }

    @Test
    fun `build with AVAILABLE_INVENTORY_COUNT filter queries totalAvailableQuantity`() {
        val filters = InternalProductFilters(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = ProductViewColumn.AVAILABLE_INVENTORY_COUNT,
                    comparator = GREATER_THAN,
                    type = NUMBER,
                    intValue = 10,
                ),
            ),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.GreaterThan &&
                condition.fieldName == IndexedProduct.TOTAL_AVAILABLE_QUANTITY &&
                condition.fieldValue == 10L
        }
    }

    @Test
    fun `build with ON_HAND_INVENTORY_COUNT filter throws exception`() {
        val filters = InternalProductFilters(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = ProductViewColumn.ON_HAND_INVENTORY_COUNT,
                    comparator = GREATER_THAN,
                    type = NUMBER,
                    intValue = 10,
                ),
            ),
        )

        assertThatThrownBy {
            brandProductQueryBuilder.build(brandToken, filters)
        }.isIllegalStateException("Unsupported product view column: ON_HAND_INVENTORY_COUNT")
    }

    @Test
    fun `build with OUT_OF_STOCK state filter excludes only isDormant true when the dormant gate is on`() {
        val result = brandProductQueryBuilder.build(brandToken, InternalProductFilters(state = StateCategory.OUT_OF_STOCK))

        with(result.conditions()) {
            assertThat(this).anyMatch { it.isDormantNotTrue() }
            assertThat(this).noneMatch { it is Condition.Equal && it.fieldName == IndexedProduct.IS_DORMANT }
        }
    }

    @Test
    fun `build with OUT_OF_STOCK state filter ignores dormancy when the dormant gate is off`() {
        settingsMutator.writeSingleValue(EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927, false)

        val result = brandProductQueryBuilder.build(brandToken, InternalProductFilters(state = StateCategory.OUT_OF_STOCK))

        assertThat(result.conditions()).noneMatch { it.isOnDormantField() }
    }

    @Test
    fun `dormancy never constrains any state filter other than OUT_OF_STOCK`() {
        (StateCategory.entries - StateCategory.OUT_OF_STOCK).forEach { state ->
            val result = brandProductQueryBuilder.build(brandToken, InternalProductFilters(state = state))

            assertThat(result.conditions()).noneMatch { it.isOnDormantField() }
        }
    }

    @Test
    fun `buildStateAggregations includes all the state categories`() {
        val aggregations = brandProductQueryBuilder.buildStateAggregations(brandToken)
        assertThat(aggregations).hasSize(STATE_CATEGORIES.size)

        val categoryNames = aggregations.map { it.name }
        assertThat(categoryNames).containsExactlyElementsOf(STATE_CATEGORIES.map { it.name })
    }

    @Test
    fun `build with FIRST_SHIP_DATE filter creates appropriate query`() {
        val startDateTime = 1612137600000L
        val endDateTime = 1614556800000L

        val dateTimeRange = BrandProductFilter.DateTimeRange(
            startDateTime = startDateTime,
            endDateTime = endDateTime,
        )

        val firstShipDateFilter = BrandProductFilter(
            productViewColumn = ProductViewColumn.FIRST_SHIP_DATE,
            comparator = Comparator.BETWEEN,
            type = Type.DATETIME_RANGE,
            dateTimeRange = dateTimeRange,
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(firstShipDateFilter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(4) // Brand token + SOFT_DELETED + range conditions (gte + lte)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.GreaterThanOrEqual &&
                condition.fieldName == ProductViewColumn.FIRST_SHIP_DATE.fieldName &&
                condition.fieldValue == startDateTime
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.LessThanOrEqual &&
                condition.fieldName == ProductViewColumn.FIRST_SHIP_DATE.fieldName &&
                condition.fieldValue == endDateTime
        }
    }

    @Test
    fun `build with CUSTOMIZABLE filter creates appropriate query`() {
        val customizableFilter = BrandProductFilter(
            productViewColumn = ProductViewColumn.CUSTOMIZABLE,
            comparator = EQUAL_TO,
            type = Type.BOOLEAN,
            booleanValue = true,
        )

        val filters = InternalProductFilters(
            brandProductFilters = listOf(customizableFilter),
        )

        val result = brandProductQueryBuilder.build(brandToken, filters)

        val filterClauses = result.queryUnits.filterIsInstance<Clause.FilterQuery>()
        assertThat(filterClauses).hasSize(2)

        val conditions = filterClauses.flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()
        assertThat(conditions).hasSize(3)

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct::brandToken.name &&
                condition.fieldValue == brandToken.id
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.NotEqual &&
                condition.fieldName == IndexedProduct.LIFECYCLE_STATE &&
                condition.fieldValue == "SOFT_DELETED"
        }

        assertThat(conditions).anyMatch { condition ->
            condition is Condition.Equal &&
                condition.fieldName == IndexedProduct.HAS_ACTIVE_CUSTOMIZATIONS &&
                condition.fieldValue == true
        }
    }
}

private fun ElasticsearchQueryBuilder.conditions(): List<Condition> =
    queryUnits.filterIsInstance<Clause.FilterQuery>().flatMap { it.queryBuilder.queryUnits }.filterIsInstance<Condition>()

private fun Condition.isOnDormantField(): Boolean =
    (this is Condition.Equal && fieldName == IndexedProduct.IS_DORMANT) ||
        (this is Condition.NotEqual && fieldName == IndexedProduct.IS_DORMANT)

private fun Condition.isDormantNotTrue(): Boolean =
    this is Condition.NotEqual && fieldName == IndexedProduct.IS_DORMANT && fieldValue == true
