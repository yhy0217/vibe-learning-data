package com.faire.carts.cart_markdown

import com.faire.carts.TestCartsAppModule
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.Companion.DETECTED_HOUR_INDEX
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.CART_ADDED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_HOUR
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRICE_CURRENCY
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRODUCT_OPTION_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.RETAILER_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.SAVINGS_CENTS
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.GlobalSecondaryIndexKeyType
import com.faire.vendor.amazon.dynamodb.GlobalSecondaryIndexSchema
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartMarkdownSignalsDynamoProviderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var provider: CartMarkdownSignalsDynamoProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    private val now get() = clock.currentDateTime()

    @BeforeEach
    fun createTableWithDetectedHourIndex() {
        dynamoDBTableFactory.recreateTable(
            provider.getTableName(),
            DynamoDBKeySchema(
                partitionKeyName = RETAILER_TOKEN,
                sortKeyName = PRODUCT_OPTION_TOKEN,
                globalSecondaryIndex = GlobalSecondaryIndexSchema(
                    indexName = DETECTED_HOUR_INDEX,
                    globalSecondaryIndexHashKey = DETECTED_HOUR to GlobalSecondaryIndexKeyType.STRING,
                    globalSecondaryIndexSortKey = DETECTED_AT to GlobalSecondaryIndexKeyType.STRING,
                ),
            ),
        )
    }

    @Test
    fun `getRetailersWithSignals returns each retailer with a row detected within the window`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()

        seed(
            mapOf(
                CartMarkdownSignalKey(retailerToken, Token.generate()) to signalValue(detectedAt = now.minusHours(2)),
                CartMarkdownSignalKey(retailerToken, Token.generate()) to signalValue(detectedAt = now.minusHours(1)),
                CartMarkdownSignalKey(otherRetailerToken, Token.generate()) to
                    signalValue(detectedAt = now.minusHours(3)),
            ),
        )

        assertThat(provider.getRetailersWithSignals(DateTimeRange(now.minusHours(8), now)))
            .containsExactlyInAnyOrder(retailerToken, otherRetailerToken)
    }

    @Test
    fun `getRetailersWithSignals excludes rows whose detected_at is outside the window`() {
        seed(
            mapOf(
                CartMarkdownSignalKey(Token.generate(), Token.generate()) to
                    signalValue(detectedAt = now.minusHours(9)),
            ),
        )

        assertThat(provider.getRetailersWithSignals(DateTimeRange(now.minusHours(8), now))).isEmpty()
    }

    @Test
    fun `getRetailersWithSignals excludes rows detected earlier in the window's first hour`() {
        val windowStart = now.hourOfDay().roundFloorCopy().plusMinutes(30)
        val retailerToken = Token.generate<RETAILER>()
        seed(
            mapOf(
                CartMarkdownSignalKey(Token.generate(), Token.generate()) to
                    signalValue(detectedAt = windowStart.minusMinutes(10)),
                CartMarkdownSignalKey(retailerToken, Token.generate()) to
                    signalValue(detectedAt = windowStart.plusMinutes(10)),
            ),
        )

        assertThat(provider.getRetailersWithSignals(DateTimeRange(windowStart, windowStart.plusMinutes(20))))
            .containsExactly(retailerToken)
    }

    @Test
    fun `getRetailersWithSignals throws on a row with a missing attribute`() {
        seedValidRow()
        putRawRow(validAttributes() - PRICE_CURRENCY)

        assertThatThrownBy { provider.getRetailersWithSignals(DateTimeRange(now.minusHours(8), now)) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("is missing '$PRICE_CURRENCY'")
    }

    @Test
    fun `getRetailersWithSignals throws on a row with an unparseable timestamp`() {
        seedValidRow()
        putRawRow(validAttributes() + (CART_ADDED_AT to "not-a-timestamp"))

        assertThatThrownBy { provider.getRetailersWithSignals(DateTimeRange(now.minusHours(8), now)) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `getRetailersWithSignals throws on a row with a string-typed cents attribute`() {
        seedValidRow()
        putRawRow(validAttributes() + (SAVINGS_CENTS to "1000"))

        assertThatThrownBy { provider.getRetailersWithSignals(DateTimeRange(now.minusHours(8), now)) }
            .isInstanceOf(ClassCastException::class.java)
    }

    @Test
    fun `getSignalsForRetailer returns every row for that retailer with all attributes`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        val expectedValue = signalValue(detectedAt = now.minusHours(1))

        seed(
            mapOf(
                CartMarkdownSignalKey(expectedRetailerToken, optionToken) to expectedValue,
                CartMarkdownSignalKey(expectedRetailerToken, otherOptionToken) to signalValue(detectedAt = now),
                CartMarkdownSignalKey(Token.generate(), optionToken) to signalValue(detectedAt = now),
            ),
        )

        val signals = provider.getSignalsForRetailer(expectedRetailerToken, DateTimeRange(now.minusHours(8), now))

        assertThat(signals.map { it.productOptionToken }).containsExactlyInAnyOrder(optionToken, otherOptionToken)
        with(signals.single { it.productOptionToken == optionToken }) {
            assertThat(retailerToken).isEqualTo(expectedRetailerToken)
            assertThat(value)
                .usingRecursiveComparison()
                .ignoringFields("cartAddedAt", "dropDetectedAt", "detectedAt")
                .isEqualTo(expectedValue)
            assertThat(value.cartAddedAt.millis).isEqualTo(expectedValue.cartAddedAt.millis)
            assertThat(value.dropDetectedAt.millis).isEqualTo(expectedValue.dropDetectedAt.millis)
            assertThat(value.detectedAt.millis).isEqualTo(expectedValue.detectedAt.millis)
        }
    }

    @Test
    fun `getSignalsForRetailer excludes rows whose detected_at is outside the window`() {
        val retailerToken = Token.generate<RETAILER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seed(
            mapOf(
                CartMarkdownSignalKey(retailerToken, optionToken) to signalValue(detectedAt = now.minusMinutes(30)),
                CartMarkdownSignalKey(retailerToken, Token.generate()) to signalValue(detectedAt = now.minusHours(5)),
            ),
        )

        assertThat(
            provider.getSignalsForRetailer(retailerToken, DateTimeRange(now.minusHours(1), now))
                .map { it.productOptionToken },
        ).containsExactly(optionToken)
    }

    private fun seed(signals: Map<CartMarkdownSignalKey, CartMarkdownSignalValue>) {
        dataProviderTester.insertIntoDynamo(provider, signals, reset = false)
    }

    private fun seedValidRow() {
        seed(
            mapOf(
                CartMarkdownSignalKey(Token.generate(), Token.generate()) to
                    signalValue(detectedAt = now.minusHours(1)),
            ),
        )
    }

    private fun validAttributes(): Map<String, Any> {
        return provider.convertToDynamoDBAttributes(signalValue(detectedAt = now.minusHours(1)))
    }

    private fun putRawRow(attributes: Map<String, Any>) {
        dynamoDBClient.putItem(
            tableName = provider.getTableName(),
            key = DynamoDBKey(
                partition = RETAILER_TOKEN to Token.generate<RETAILER>().id,
                sort = PRODUCT_OPTION_TOKEN to Token.generate<PRODUCT_OPTION>().id,
            ),
            attributes = attributes,
        )
    }

    private fun signalValue(detectedAt: DateTime): CartMarkdownSignalValue {
        return CartMarkdownSignalValue(
            priceCurrency = CurrencyUnit.EUR,
            cartAddPriceCents = 6_000L,
            currentPriceCents = 5_000L,
            savingsCents = 1_000L,
            cartToken = Token.generate<CART>(),
            cartItemToken = Token.generate<CART_ITEM>(),
            productToken = Token.generate<PRODUCT>(),
            brandToken = Token.generate<BRAND>(),
            cartAddedAt = now.minusDays(10),
            dropDetectedAt = now.minusDays(1),
            detectedAt = detectedAt,
        )
    }
}
