package com.faire.catalogs.products.search.query.filters

import com.faire.api.isIllegalStateException
import com.faire.catalogs.products.search.query.filters.service.apply
import com.faire.catalogs.products.search.query.filters.service.fieldName
import com.faire.catalogs.products.search.query.filters.service.fieldValue
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.DateTimeRange
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.vendor.elastic.elasticsearch.ElasticsearchQueryBuilderAssert.Companion.assertQueryBuilder
import com.faire.vendor.elastic.elasticsearch.client.TestElasticsearchQueryBuilderFactory
import com.faire.vendor.elastic.elasticsearch.queries.Condition
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchBrandProductQueryComparatorTest {
    private val queryBuilder: ElasticsearchQueryBuilder.Factory =
        TestElasticsearchQueryBuilderFactory.createQueryBuilderFactory()

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        TestErrorAppender.reset()
    }

    @Test
    fun `CONTAINS comparator creates wildcard query with asterisks`() {
        val result = Comparator.CONTAINS.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasWildcard(
            fieldName = "field",
            pattern = "*test*",
            caseInsensitive = true,
        )
    }

    @Test
    fun `NOT_CONTAINS comparator creates mustNot query with match`() {
        val result = Comparator.NOT_CONTAINS.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasMustNot {
            hasWildcard(
                fieldName = "field",
                pattern = "*test*",
                caseInsensitive = true,
            )
        }
    }

    @Test
    fun `STARTS_WITH comparator creates wildcard query with trailing asterisk`() {
        val result = Comparator.STARTS_WITH.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasWildcard(
            fieldName = "field",
            pattern = "test*",
            caseInsensitive = true,
        )
    }

    @Test
    fun `ENDS_WITH comparator creates wildcard query with leading asterisk`() {
        val result = Comparator.ENDS_WITH.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasWildcard(
            fieldName = "field",
            pattern = "*test",
            caseInsensitive = true,
        )
    }

    @Test
    fun `EQUAL_TO comparator creates eq query`() {
        val result = EQUAL_TO.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "field",
            fieldValue = "test",
        )
    }

    @Test
    fun `EQUAL_TO comparator with boolean field creates eq query with a real boolean value`() {
        val result = EQUAL_TO.apply(
            fieldValue = true,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "field",
            fieldValue = true,
        )
    }

    @Test
    fun `EQUAL_TO comparator with false boolean field creates eq query with a real boolean value`() {
        val result = EQUAL_TO.apply(
            fieldValue = false,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "field",
            fieldValue = false,
        )
    }

    @Test
    fun `BETWEEN comparator with DateTimeRange creates range query`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
            endDateTime = 2000L,
        )

        val result = Comparator.BETWEEN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        result.assertRangeQuery(
            fieldName = "field",
            gte = 1000L,
            lte = 2000L,
        )
    }

    @Test
    fun `BETWEEN comparator with invalid DateTimeRange returns null and logs error`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
        )

        val result = Comparator.BETWEEN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Expected valid DateTimeRange with startDateTime and endDateTime not null",
        )
    }

    @Test
    fun `BETWEEN comparator with non-DateTimeRange returns null and logs error`() {
        val result = Comparator.BETWEEN.apply(
            fieldValue = "not a DateTimeRange",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Expected valid DateTimeRange with startDateTime and endDateTime not null",
        )
    }

    @Test
    fun `LESS_THAN comparator with number creates lt query`() {
        val result = Comparator.LESS_THAN.apply(
            fieldValue = 10L,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThan(
            fieldName = "field",
            fieldValue = 10L,
        )
    }

    @Test
    fun `LESS_THAN comparator with non-number returns null and logs error`() {
        val result = Comparator.LESS_THAN.apply(
            fieldValue = "not a number",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Expected Number but got String",
        )
    }

    @Test
    fun `GREATER_THAN comparator with number creates gt query`() {
        val result = Comparator.GREATER_THAN.apply(
            fieldValue = 10L,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasGreaterThan(
            fieldName = "field",
            fieldValue = 10L,
        )
    }

    @Test
    fun `GREATER_THAN comparator with non-number returns null`() {
        val result = Comparator.GREATER_THAN.apply(
            fieldValue = "not a number",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Expected Number but got String",
        )
    }

    @Test
    fun `LESS_THAN_OR_EQUAL_TO comparator with number creates lte query`() {
        val result = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = 10L,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThanOrEqual(
            fieldName = "field",
            fieldValue = 10L,
        )
    }

    @Test
    fun `LESS_THAN_OR_EQUAL_TO comparator with non-number returns null and logs error`() {
        val result = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = "not a number",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Expected Number but got String",
        )
    }

    @Test
    fun `COMPARATOR_UNKNOWN returns null`() {
        val result = Comparator.COMPARATOR_UNKNOWN.apply(
            fieldValue = "test",
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `EQUAL_TO comparator with string field uses keyword field`() {
        val result = EQUAL_TO.apply(
            fieldValue = "test",
            fieldName = ProductViewColumn.PRODUCT_NAME.fieldName(EQUAL_TO),
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "${ProductViewColumn.PRODUCT_NAME.fieldName}.keyword",
            fieldValue = "test",
        )
    }

    @Test
    fun `EQUAL_TO comparator with non-string field does not use keyword field`() {
        val result = EQUAL_TO.apply(
            fieldValue = 10L,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "field",
            fieldValue = "10",
        )
    }

    @Test
    fun `EQUAL_TO comparator with nested string field uses keyword field`() {
        val result = EQUAL_TO.apply(
            fieldValue = "test",
            fieldName = ProductViewColumn.SKU.fieldName(EQUAL_TO),
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasEq(
            fieldName = "${ProductViewColumn.SKU.fieldName}.keyword",
            fieldValue = "test",
        )
    }

    @Test
    fun `LESS_THAN comparator with DateTimeRange with only start date creates lt query`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
        )

        val result = Comparator.LESS_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThan(
            fieldName = "field",
            fieldValue = 1000L,
        )
    }

    @Test
    fun `LESS_THAN comparator with DateTimeRange with only end date creates lt query`() {
        val dateTimeRange = DateTimeRange(
            endDateTime = 2000L,
        )

        val result = Comparator.LESS_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThan(
            fieldName = "field",
            fieldValue = 2000L,
        )
    }

    @Test
    fun `GREATER_THAN comparator with DateTimeRange with only start date creates gt query`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
        )

        val result = Comparator.GREATER_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasGreaterThan(
            fieldName = "field",
            fieldValue = 1000L,
        )
    }

    @Test
    fun `GREATER_THAN comparator with DateTimeRange with only end date creates gt query`() {
        val dateTimeRange = DateTimeRange(
            endDateTime = 2000L,
        )

        val result = Comparator.GREATER_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasGreaterThan(
            fieldName = "field",
            fieldValue = 2000L,
        )
    }

    @Test
    fun `LESS_THAN_OR_EQUAL_TO comparator with DateTimeRange with only start date creates lte query`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
        )

        val result = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThanOrEqual(
            fieldName = "field",
            fieldValue = 1000L,
        )
    }

    @Test
    fun `LESS_THAN_OR_EQUAL_TO comparator with DateTimeRange with only end date creates lte query`() {
        val dateTimeRange = DateTimeRange(
            endDateTime = 2000L,
        )

        val result = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(result).hasLessThanOrEqual(
            fieldName = "field",
            fieldValue = 2000L,
        )
    }

    @Test
    fun `DateTimeRange with neither start nor end date returns null for numerical operators`() {
        val emptyDateTimeRange = DateTimeRange()

        val lessThanResult = Comparator.LESS_THAN.apply(
            fieldValue = emptyDateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        val greaterThanResult = Comparator.GREATER_THAN.apply(
            fieldValue = emptyDateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        val lessThanOrEqualResult = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = emptyDateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )

        assertThat(lessThanResult).isNull()
        assertThat(greaterThanResult).isNull()
        assertThat(lessThanOrEqualResult).isNull()
    }

    @Test
    fun `DateTimeRange with both start and end dates uses start date for numerical operators`() {
        val dateTimeRange = DateTimeRange(
            startDateTime = 1000L,
            endDateTime = 2000L,
        )

        val lessThanResult = Comparator.LESS_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        val greaterThanResult = Comparator.GREATER_THAN.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        val lessThanOrEqualResult = Comparator.LESS_THAN_OR_EQUAL_TO.apply(
            fieldValue = dateTimeRange,
            fieldName = "field",
            queryBuilderFactory = queryBuilder,
        )!!

        assertQueryBuilder(lessThanResult).hasLessThan(
            fieldName = "field",
            fieldValue = 1000L,
        )

        assertQueryBuilder(greaterThanResult).hasGreaterThan(
            fieldName = "field",
            fieldValue = 1000L,
        )

        assertQueryBuilder(lessThanOrEqualResult).hasLessThanOrEqual(
            fieldName = "field",
            fieldValue = 1000L,
        )
    }

    @Test
    fun `AVAILABLE_INVENTORY_COUNT and INVENTORY_COUNT resolve to totalAvailableQuantity`() {
        assertThat(ProductViewColumn.AVAILABLE_INVENTORY_COUNT.fieldName)
            .isEqualTo(IndexedProduct.TOTAL_AVAILABLE_QUANTITY)
        assertThat(ProductViewColumn.INVENTORY_COUNT.fieldName)
            .isEqualTo(IndexedProduct.TOTAL_AVAILABLE_QUANTITY)
    }

    @Test
    fun `ON_HAND_INVENTORY_COUNT is rejected as unsupported in Elasticsearch queries`() {
        assertThatThrownBy { ProductViewColumn.ON_HAND_INVENTORY_COUNT.fieldName }
            .isIllegalStateException("Unsupported product view column: ON_HAND_INVENTORY_COUNT")
    }
}

private fun ElasticsearchQueryBuilder.assertRangeQuery(
    fieldName: String,
    gte: Long? = null,
    lte: Long? = null,
) {
    val conditions = queryUnits.filterIsInstance<Condition>()
    assertThat(conditions).hasSize(2)

    if (gte != null) {
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.GreaterThanOrEqual &&
                condition.fieldName == fieldName &&
                condition.fieldValue == gte
        }
    }

    if (lte != null) {
        assertThat(conditions).anyMatch { condition ->
            condition is Condition.LessThanOrEqual &&
                condition.fieldName == fieldName &&
                condition.fieldValue == lte
        }
    }
}
