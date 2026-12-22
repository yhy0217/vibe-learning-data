package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.DateTimeRange
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductFilter.Type
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)

/**
 * Set of comparators that are expected to be used with keyword fields.
 * These comparators are used for string matching and should be applied to fields with a .keyword
 * suffix in Elasticsearch, depending on the filter type.
 */
private val WILDCARD_COMPARATORS = setOf(
    Comparator.CONTAINS,
    Comparator.NOT_CONTAINS,
    Comparator.STARTS_WITH,
    Comparator.ENDS_WITH,
)
private val KEYWORD_COMPARATORS = setOf(
    Comparator.EQUAL_TO,
)

/**
 * Extension function to apply a [Comparator] to a field value and field name.
 * At this point, we expect the fields to be validated.
 */
internal fun Comparator.apply(
    fieldValue: Any,
    fieldName: String,
    queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
): ElasticsearchQueryBuilder? {
    return when (this) {
        Comparator.CONTAINS -> queryBuilderFactory.create().matchWildcard(
            fieldName = fieldName,
            fieldValue = "*$fieldValue*",
            caseInsensitive = true,
        )
        Comparator.NOT_CONTAINS -> queryBuilderFactory.create().mustNot(
            queryBuilderFactory.create().matchWildcard(
                fieldName = fieldName,
                fieldValue = "*$fieldValue*",
                caseInsensitive = true,
            ),
        )
        Comparator.STARTS_WITH -> queryBuilderFactory.create().matchWildcard(
            fieldName = fieldName,
            fieldValue = "$fieldValue*",
            caseInsensitive = true,
        )
        Comparator.ENDS_WITH -> queryBuilderFactory.create().matchWildcard(
            fieldName = fieldName,
            fieldValue = "*$fieldValue",
            caseInsensitive = true,
        )
        // Boolean values (e.g. CUSTOMIZABLE, PREORDERABLE) are passed to the `Boolean` addEq
        // overload rather than stringified, so the ES term query is built with a real JSON
        // boolean. ES's boolean field mapper happens to also accept the strings "true"/"false"
        // for a term query, which is why the string-only version of this branch worked
        // previously for PREORDERABLE - but relying on that implicit coercion is fragile and
        // undocumented, so we send the value with its native type wherever we have it.
        Comparator.EQUAL_TO -> when (fieldValue) {
            is Boolean -> queryBuilderFactory.create().addEq(
                fieldName = fieldName,
                fieldValue = fieldValue,
            )
            else -> queryBuilderFactory.create().addEq(
                fieldName = fieldName,
                fieldValue = fieldValue.toString(),
            )
        }
        Comparator.BETWEEN ->
            fieldValue.asDateTimeRange?.let { dateTimeRange ->
                queryBuilderFactory.create()
                    .addGte(fieldName = fieldName, fieldValue = dateTimeRange.startDateTime!!)
                    .addLte(fieldName = fieldName, fieldValue = dateTimeRange.endDateTime!!)
            }
        Comparator.LESS_THAN ->
            fieldValue.asNumber?.let { numericFieldValue ->
                queryBuilderFactory.create().addLt(
                    fieldName = fieldName,
                    fieldValue = numericFieldValue,
                )
            }
        Comparator.GREATER_THAN ->
            fieldValue.asNumber?.let { numericFieldValue ->
                queryBuilderFactory.create().addGt(
                    fieldName = fieldName,
                    fieldValue = numericFieldValue,
                )
            }
        Comparator.LESS_THAN_OR_EQUAL_TO ->
            fieldValue.asNumber?.let { numericFieldValue ->
                queryBuilderFactory.create().addLte(
                    fieldName = fieldName,
                    fieldValue = numericFieldValue,
                )
            }
        Comparator.COMPARATOR_UNKNOWN -> null
    }
}

/**
 * Extension function to get the field name for a [ProductViewColumn].
 */
internal val ProductViewColumn.fieldName: String
    get() = fieldName()

/**
 * Extension function to get the field name for a [ProductViewColumn] with an optional [Comparator].
 *
 * The [ProductViewColumn.AVAILABLE_INVENTORY_COUNT] and deprecated [ProductViewColumn.INVENTORY_COUNT]
 * filters resolve to [IndexedProduct.TOTAL_AVAILABLE_QUANTITY] (on_hand − committed).
 */
internal fun ProductViewColumn.fieldName(comparator: Comparator? = null): String {
    val useWildcard = comparator in WILDCARD_COMPARATORS
    val useKeyword = comparator in KEYWORD_COMPARATORS

    return when (this) {
        ProductViewColumn.PRODUCT_NAME -> when {
            useWildcard -> IndexedProduct.NAME_WILDCARD
            useKeyword -> IndexedProduct.NAME_KEYWORD
            else -> IndexedProduct.NAME
        }
        ProductViewColumn.PRODUCT_TYPE -> IndexedProduct.TAXONOMY_TYPE_TOKEN
        ProductViewColumn.BRAND_PRODUCT_TAG -> IndexedProduct.BRAND_PRODUCT_TAGS
        ProductViewColumn.DATE_ADDED -> IndexedProduct.PRODUCT_CREATED_AT
        ProductViewColumn.LISTING_QUALITY_ISSUE -> IndexedProduct.LISTING_QUALITY_ISSUES
        ProductViewColumn.LISTING_QUALITY_RECOMMENDATION -> IndexedProduct.LISTING_QUALITY_RECOMMENDATIONS
        ProductViewColumn.CUSTOMIZABLE -> IndexedProduct.HAS_ACTIVE_CUSTOMIZATIONS
        ProductViewColumn.INVENTORY_COUNT,
        ProductViewColumn.AVAILABLE_INVENTORY_COUNT,
        -> IndexedProduct.TOTAL_AVAILABLE_QUANTITY
        ProductViewColumn.FIRST_SHIP_DATE -> IndexedProduct.EXPECTED_SHIP_DATE
        ProductViewColumn.SKU -> when {
            useWildcard -> IndexedProduct.OPTION_SKU_WILDCARD
            useKeyword -> IndexedProduct.OPTION_SKU_KEYWORD
            else -> IndexedProduct.OPTION_SKU
        }
        ProductViewColumn.FULFILLED_BY,
        ProductViewColumn.IS_READY_TO_PUBLISH,
        ProductViewColumn.ON_HAND_INVENTORY_COUNT,
        ProductViewColumn.PREORDERABLE,
        ProductViewColumn.PRODUCT_VIEW_COLUMN_UNKNOWN,
        -> error("Unsupported product view column: $this")
    }
}

/**
 * Extension function to get the field value for a [BrandProductFilter].
 */
internal val BrandProductFilter.fieldValue: Any?
    get() = when (type) {
        Type.NUMBER -> intValue
        Type.STRING -> stringValue
        Type.DATETIME_RANGE -> dateTimeRange
        Type.BOOLEAN -> booleanValue
        Type.TYPE_UNKNOWN, null -> null
    }

/**
 * Extension function to get field value as Number (including DateTimeRange).
 */
internal val Any.asNumber: Number?
    get() = when (this) {
        is Number -> this
        is DateTimeRange -> this.startDateTime ?: this.endDateTime
        else -> {
            logger.error("Expected Number but got ${this::class.simpleName}")
            null
        }
    }

/**
 * Extension function to get field value as DateTimeRange making sure both start and end are not null.
 */
internal val Any.asDateTimeRange: DateTimeRange?
    get() = (this as? DateTimeRange).takeIf {
        it?.startDateTime != null && it.endDateTime != null
    } ?: run {
        logger.error("Expected valid DateTimeRange with startDateTime and endDateTime not null")
        null
    }
