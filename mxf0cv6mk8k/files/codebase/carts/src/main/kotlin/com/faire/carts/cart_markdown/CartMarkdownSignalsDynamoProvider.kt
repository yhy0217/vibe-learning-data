package com.faire.carts.cart_markdown

import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.BRAND_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CART_ADDED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CART_ADD_PRICE_CENTS
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CART_ITEM_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CART_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CURRENT_PRICE_CENTS
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_HOUR
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DROP_DETECTED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRICE_CURRENCY
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRODUCT_OPTION_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRODUCT_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.RETAILER_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.SAVINGS_CENTS
import com.faire.carts.cart_markdown.CartMarkdownSignalsScanMetric.Labels
import com.faire.carts.cart_markdown.CartMarkdownSignalsScanMetric.Result
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionComparatorCondition
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionCondition
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.format.DateTimeFormat
import org.joda.time.format.ISODateTimeFormat

private val CART_MARKDOWN_SIGNALS_ENTRY = DataSetDynamoEntry(
    tableName = "cart_markdown_signals",
    partitionKey = RETAILER_TOKEN,
    sortKey = PRODUCT_OPTION_TOKEN,
    tableNamingSchema = TableNamingSchema.LEGACY,
)

private val DETECTED_HOUR_FORMATTER = DateTimeFormat.forPattern("yyyy-MM-dd'T'HH").withZoneUTC()
private val DETECTED_AT_FORMATTER = ISODateTimeFormat.dateHourMinuteSecondFraction().withZoneUTC()

/**
 * Read-only access to the `cart_markdown_signals` DynamoDB table, populated by the `cart_markdown_signals` DAG in the
 * datascience repo. The backend never writes to this table, so [convertToDynamoDBAttributes] exists only to support
 * test seeding.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartMarkdownSignalsDynamoProvider @Inject constructor() :
    DynamoBackedDataProvider<CartMarkdownSignalKey, CartMarkdownSignalValue>(CART_MARKDOWN_SIGNALS_ENTRY) {
    private val cartMarkdownSignalsTableName by lazy {
        CART_MARKDOWN_SIGNALS_ENTRY.getEnvSpecificTableName(env)
    }

    /**
     * Returns the retailers with a row whose `detected_at` falls in [detectedAtRange], querying one
     * [DETECTED_HOUR_INDEX] partition per UTC hour the range touches.
     */
    fun getRetailersWithSignals(detectedAtRange: DateTimeRange): Set<Token<RETAILER>> {
        val signals = detectedHours(detectedAtRange)
            .flatMap { detectedHour ->
                dynamoDBClient.queryAllPages(
                    tableName = cartMarkdownSignalsTableName,
                    key = DynamoDBKey(partition = DETECTED_HOUR to detectedHour),
                    indexName = DETECTED_HOUR_INDEX,
                    conditionExpression = DynamoDBExpressionCondition().and(
                        property = DETECTED_AT,
                        comparator = DynamoDBExpressionComparatorCondition.BETWEEN,
                        values = mapOf(
                            "detectedAtStart" to toDynamoUtc(detectedAtRange.startDate),
                            "detectedAtEnd" to toDynamoUtc(detectedAtRange.endDate),
                        ),
                    ),
                )
            }
            .map(::parseSignal)
            .toList()

        if (signals.isEmpty()) {
            CartMarkdownSignalsScanMetric.increment(Labels.RESULT withValue Result.EMPTY_SCAN)
        } else {
            CartMarkdownSignalsScanMetric.record(signals.size.toLong(), Labels.RESULT withValue Result.ACCEPTED)
        }

        return signals.mapToSet { it.retailerToken }
    }

    fun getSignalsForRetailer(
        retailerToken: Token<RETAILER>,
        detectedAtRange: DateTimeRange,
    ): List<CartMarkdownSignal> {
        return dynamoDBClient.queryAllPages(
            tableName = cartMarkdownSignalsTableName,
            key = DynamoDBKey(partition = RETAILER_TOKEN to retailerToken.id),
        )
            .map(::parseSignal)
            .filter { it.value.detectedAt in detectedAtRange }
            .toList()
    }

    override fun getPartitionAndSortKey(key: CartMarkdownSignalKey): PartitionKeySortKey {
        return PartitionKeyStringSortKey(
            partitionKey = key.retailerToken.id,
            sortKey = key.productOptionToken.id,
        )
    }

    override fun convertToDynamoDBAttributes(value: CartMarkdownSignalValue): Map<String, Any> {
        return mapOf(
            PRICE_CURRENCY to value.priceCurrency.code,
            CART_ADD_PRICE_CENTS to value.cartAddPriceCents,
            CURRENT_PRICE_CENTS to value.currentPriceCents,
            SAVINGS_CENTS to value.savingsCents,
            CART_TOKEN to value.cartToken.id,
            CART_ITEM_TOKEN to value.cartItemToken.id,
            PRODUCT_TOKEN to value.productToken.id,
            BRAND_TOKEN to value.brandToken.id,
            CART_ADDED_AT to value.cartAddedAt,
            DROP_DETECTED_AT to value.dropDetectedAt,
            DETECTED_AT to toDynamoUtc(value.detectedAt),
            DETECTED_HOUR to DETECTED_HOUR_FORMATTER.print(value.detectedAt),
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): CartMarkdownSignalValue {
        return CartMarkdownSignalValue(
            priceCurrency = item.requireAttribute<String>(PRICE_CURRENCY).let { code ->
                requireNotNull(code.toCurrencyUnit()) { "Unknown $PRICE_CURRENCY '$code'" }
            },
            cartAddPriceCents = item.requireAttribute<Number>(CART_ADD_PRICE_CENTS).toLong(),
            currentPriceCents = item.requireAttribute<Number>(CURRENT_PRICE_CENTS).toLong(),
            savingsCents = item.requireAttribute<Number>(SAVINGS_CENTS).toLong(),
            cartToken = item.requireAttribute<String>(CART_TOKEN).toToken<CART>(),
            cartItemToken = item.requireAttribute<String>(CART_ITEM_TOKEN).toToken<CART_ITEM>(),
            productToken = item.requireAttribute<String>(PRODUCT_TOKEN).toToken<PRODUCT>(),
            brandToken = item.requireAttribute<String>(BRAND_TOKEN).toToken<BRAND>(),
            cartAddedAt = item.requireDateTime(CART_ADDED_AT),
            dropDetectedAt = item.requireDateTime(DROP_DETECTED_AT),
            detectedAt = item.requireDateTime(DETECTED_AT),
        )
    }

    object DynamoDBColumns {
        const val RETAILER_TOKEN = "retailer_token"
        const val PRODUCT_OPTION_TOKEN = "product_option_token"
        const val PRICE_CURRENCY = "price_currency"
        const val CART_ADD_PRICE_CENTS = "cart_add_price_cents"
        const val CURRENT_PRICE_CENTS = "current_price_cents"
        const val SAVINGS_CENTS = "savings_cents"
        const val CART_TOKEN = "cart_token"
        const val CART_ITEM_TOKEN = "cart_item_token"
        const val PRODUCT_TOKEN = "product_token"
        const val BRAND_TOKEN = "brand_token"
        const val CART_ADDED_AT = "cart_added_at"
        const val DROP_DETECTED_AT = "drop_detected_at"
        const val DETECTED_AT = "detected_at"
        const val DETECTED_HOUR = "detected_hour"
    }

    private fun detectedHours(detectedAtRange: DateTimeRange): Sequence<String> {
        return generateSequence(detectedAtRange.startDate.withZone(DateTimeZone.UTC).hourOfDay().roundFloorCopy()) { it.plusHours(1) }
            .takeWhile { !it.isAfter(detectedAtRange.endDate) }
            .map(DETECTED_HOUR_FORMATTER::print)
    }

    private fun toDynamoUtc(dateTime: DateTime): String = DETECTED_AT_FORMATTER.print(dateTime)

    private fun parseSignal(item: DynamoDBItem): CartMarkdownSignal {
        return CartMarkdownSignal(
            retailerToken = item.requireAttribute<String>(RETAILER_TOKEN).toToken<RETAILER>(),
            productOptionToken = item.requireAttribute<String>(PRODUCT_OPTION_TOKEN).toToken<PRODUCT_OPTION>(),
            value = convertFromDynamoDBItem(item),
        )
    }

    private fun <T> DynamoDBItem.requireAttribute(attributeName: String): T {
        return get<T>(attributeName) ?: throw missingAttribute(this, attributeName)
    }

    private fun DynamoDBItem.requireDateTime(attributeName: String): DateTime {
        return getDateTime(attributeName) ?: throw missingAttribute(this, attributeName)
    }

    private fun missingAttribute(item: DynamoDBItem, attributeName: String): IllegalStateException {
        return IllegalStateException(
            "cart_markdown_signals row (retailer_token=${item.get<String>(RETAILER_TOKEN)}, " +
                "product_option_token=${item.get<String>(PRODUCT_OPTION_TOKEN)}) is missing '$attributeName'",
        )
    }

    companion object {
        const val DETECTED_HOUR_INDEX = "detected_hour-detected_at-index"
    }
}
