package com.faire.carts.cart_markdown

import com.faire.address.Country
import com.faire.carts.CartSetting
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.Companion.DETECTED_HOUR_INDEX
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_AT
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.DETECTED_HOUR
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.PRODUCT_OPTION_TOKEN
import com.faire.carts.cart_markdown.CartMarkdownSignalsDynamoProvider.DynamoDBColumns.RETAILER_TOKEN
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.comms_planner.braze.eventsender.CompileAndSendToBrazeJob
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.event.EventPublisher
import com.faire.core.event.RecordingEventPublisher
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.languages.Language
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.GlobalSecondaryIndexKeyType
import com.faire.vendor.amazon.dynamodb.GlobalSecondaryIndexSchema
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.faire.vendor.braze.BrazeEventName
import com.google.gson.Gson
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DISABLED_BUCKET = "disabled"

// Shared across methods because the cached injector keeps the instance bound by the first method.
private val cartReader = mockk<CartMarkdownCartReader>()

private val recipient = BrazeRecipientResolver.RecipientData(
    userToken = Token.generate<USER>(),
    localeKey = LocaleKey.FRENCH,
    currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.FRA, Language.FRA),
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartMarkdownSignalServiceTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(TestJobPublisherModule())
            install(FakeMysqlModule)
            install(FakeAmazonDynamoDbModule())
            install(FakeCaffeineProviderModule())
            install(FakeSettings.createModule(definitions = setOf(CartSetting)))
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(CartMarkdownModule)
            bind<MoneyChanger>().toInstance(
                FakeMoneyChanger().apply { conversionRateRetriever.configureRate(EUR, USD, 1.1) },
            )
            bind<EventPublisher>().to<RecordingEventPublisher>()
            bind<CartMarkdownCartReader>().toInstance(cartReader)
            bind<BrazeRecipientResolver>().toInstance(
                mockk<BrazeRecipientResolver> {
                    every { resolveForRetailer(any()) } returns recipient
                },
            )
        }
    }

    @Inject
    private lateinit var service: CartMarkdownSignalService

    @Inject
    private lateinit var provider: CartMarkdownSignalsDynamoProvider

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val cartAddedAt = DateTime(2026, 12, 1, 10, 0, 0, DateTimeZone.UTC)
    private val now get() = clock.currentDateTime().withZone(DateTimeZone.UTC)
    private val detectedAtRange get() = DateTimeRange(now.minusHours(1), now)

    private var retailerCurrency: CurrencyUnit = EUR
    private var liveItems = listOf<CartMarkdownLiveCartItem>()

    @BeforeEach
    fun setUp() {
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
        jobPublisher.clearAllJobs()
        clearMocks(cartReader)
        every { cartReader.getLiveCart(retailerToken, any()) } answers {
            CartMarkdownLiveCart(retailerCurrency, liveItems.associateBy { it.cartItemToken })
        }
    }

    @Test
    fun `enqueueBrazeEvents publishes one job per retailer with signals detected in the last hour`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        givenSignal(retailerToken, detectedAt = now)
        givenSignal(otherRetailerToken, detectedAt = now.minusMinutes(59))
        givenSignal(Token.generate(), detectedAt = now.minusMinutes(61))

        service.enqueueBrazeEvents()

        assertThat(jobPublisher.takePublishedJobs<SendCartMarkdownBrazeEventsJob>()).containsExactlyInAnyOrder(
            expectedJob(retailerToken),
            expectedJob(otherRetailerToken),
        )
    }

    @Test
    fun `enqueueBrazeEvents publishes jobs in batches of 100 retailers`() {
        val retailerTokens = List(101) { Token.generate<RETAILER>() }
        for (token in retailerTokens) {
            givenSignal(token, detectedAt = now)
        }
        val publishedCountBeforeEachBatch = mutableListOf<Int>()
        fun recordBatch() {
            publishedCountBeforeEachBatch += jobPublisher.publishedJobsCount<SendCartMarkdownBrazeEventsJob>()
            jobPublisher.beforeNextPublish(::recordBatch)
        }
        jobPublisher.beforeNextPublish(::recordBatch)

        service.enqueueBrazeEvents()

        assertThat(publishedCountBeforeEachBatch).containsExactly(0, 100)
        assertThat(jobPublisher.takePublishedJobs<SendCartMarkdownBrazeEventsJob>().map { it.retailerToken })
            .containsExactlyInAnyOrderElementsOf(retailerTokens)
    }

    @Test
    fun `enqueueBrazeEvents skips retailers the rollout setting is off for`() {
        val enabledRetailerToken = Token.generate<RETAILER>()
        disableRollout(retailerToken)
        givenSignal(retailerToken, detectedAt = now)
        givenSignal(enabledRetailerToken, detectedAt = now)

        service.enqueueBrazeEvents()

        assertThat(jobPublisher.takePublishedJobs<SendCartMarkdownBrazeEventsJob>())
            .containsExactly(expectedJob(enabledRetailerToken))
    }

    @Test
    fun `sendBrazeEventsForRetailer sends a same-currency drop unconverted`() {
        val drop = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.CART_ITEM_PRICE_DROP)
        assertThat(job.retailerToken).isEqualTo(retailerToken)
        assertThat(job.userToken).isEqualTo(recipient.userToken)
        assertThat(gson.fromJson(job.eventParametersJson, CartItemPriceDropEventParameters::class.java)).isEqualTo(
            CartItemPriceDropEventParameters(
                retailerToken = retailerToken,
                brandName = drop.brandName,
                items = listOf(
                    CartItemPriceDropEventItem(
                        productToken = drop.productToken,
                        productOptionToken = drop.productOptionToken,
                        cartAddPrice = moneyOf(6000, EUR),
                        savings = moneyOf(1000, EUR),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `sendBrazeEventsForRetailer converts savings to the retailer currency`() {
        retailerCurrency = USD
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        givenDrop(cartAddPriceCents = 2000, livePriceCents = 1500)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        val items = sentItems()
        assertThat(items.map { it.savings.amountCents to it.savings.currency })
            .containsExactly(1100L to "USD", 550L to "USD")
        assertThat(items.map { it.cartAddPrice }).containsExactly(moneyOf(6000, EUR), moneyOf(2000, EUR))
    }

    @Test
    fun `sendBrazeEventsForRetailer sends the detected savings rather than recomputing them`() {
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000, savingsCents = 700)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentItems().map { it.savings }).containsExactly(moneyOf(700, EUR))
    }

    @Test
    fun `sendBrazeEventsForRetailer sends the detected savings for a price that dropped further since detection`() {
        givenDrop(cartAddPriceCents = 10000, livePriceCents = 8500, detectedPriceCents = 9000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentItems().map { it.savings }).containsExactly(moneyOf(1000, EUR))
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a price that rose above the detected price but stays below the cart-add price`() {
        givenDrop(cartAddPriceCents = 10000, livePriceCents = 9001, detectedPriceCents = 9000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a price back at the cart-add price`() {
        givenDrop(cartAddPriceCents = 10000, livePriceCents = 10000, detectedPriceCents = 9000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a price above the cart-add price`() {
        givenDrop(cartAddPriceCents = 10000, livePriceCents = 11000, detectedPriceCents = 9000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer skips items no longer in the cart and keeps the rest`() {
        val kept = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        val removed = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        liveItems = liveItems.filter { it.cartItemToken != removed.cartItemToken }

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentItems().map { it.productToken }).containsExactly(kept.productToken)
    }

    @Test
    fun `sendBrazeEventsForRetailer skips items re-added since detection`() {
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000, liveAddedToCartAt = cartAddedAt.plusSeconds(1))

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer matches the cart-add time at second precision`() {
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000, liveAddedToCartAt = cartAddedAt.plusMillis(456))

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentItems()).hasSize(1)
    }

    @Test
    fun `sendBrazeEventsForRetailer skips items whose live price resolves to another currency`() {
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000, liveCurrency = USD)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer takes the product token and brand name from the cart items`() {
        val drop = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000, signalProductToken = Token.generate())

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        val event = sentEvents().single()
        assertThat(event.items.map { it.productToken }).containsExactly(drop.productToken)
        assertThat(event.brandName).isEqualTo(drop.brandName)
    }

    @Test
    fun `sendBrazeEventsForRetailer throws when the surviving drops span more than one brand`() {
        val otherBrandToken = Token.generate<BRAND>()
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        givenDrop(cartAddPriceCents = 2000, livePriceCents = 1500, brandToken = otherBrandToken)

        assertThatThrownBy { service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContainingAll(
                "Cart markdown signals for retailer $retailerToken span brands",
                brandToken.id,
                otherBrandToken.id,
                "the cart_markdown_signals DAG must keep only the top brand per retailer",
            )
        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer sends one event with every surviving drop`() {
        val first = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        val second = givenDrop(cartAddPriceCents = 3000, livePriceCents = 2000)
        givenDrop(cartAddPriceCents = 3000, livePriceCents = 3000, detectedPriceCents = 2000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents().single().items.map { it.productToken })
            .containsExactlyInAnyOrder(first.productToken, second.productToken)
    }

    @Test
    fun `sendBrazeEventsForRetailer orders items by savings, biggest first`() {
        val smallest = givenDrop(cartAddPriceCents = 2000, livePriceCents = 1800)
        val biggest = givenDrop(cartAddPriceCents = 6000, livePriceCents = 3000)
        val middle = givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentItems().map { it.productToken })
            .containsExactly(biggest.productToken, middle.productToken, smallest.productToken)
    }

    @Test
    fun `sendBrazeEventsForRetailer does not send when the retailer has no open cart`() {
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)
        every { cartReader.getLiveCart(retailerToken, any()) } returns null

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer skips retailers the rollout setting was turned off for after enqueueing`() {
        disableRollout(retailerToken)
        givenDrop(cartAddPriceCents = 6000, livePriceCents = 5000)

        service.sendBrazeEventsForRetailer(retailerToken, detectedAtRange)

        assertThat(sentEvents()).isEmpty()
    }

    private fun disableRollout(retailerToken: Token<RETAILER>) {
        settingsMutator.writeConfiguration(ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209) {
            segments {
                testSegment(DISABLED_BUCKET) { directValue { false } }
                default { directValue { true } }
            }
        }
        settingsMutator.override(retailerToken, ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209, DISABLED_BUCKET)
    }

    private fun sentEvents(): List<CartItemPriceDropEventParameters> {
        return jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().map {
            gson.fromJson(it.eventParametersJson, CartItemPriceDropEventParameters::class.java)
        }
    }

    private fun sentItems(): List<CartItemPriceDropEventItem> = sentEvents().flatMap { it.items }

    private fun expectedJob(retailerToken: Token<RETAILER>): SendCartMarkdownBrazeEventsJob {
        return SendCartMarkdownBrazeEventsJob(retailerToken, now.minusHours(1), now)
    }

    private fun givenDrop(
        cartAddPriceCents: Long,
        livePriceCents: Long,
        detectedPriceCents: Long = livePriceCents,
        savingsCents: Long = cartAddPriceCents - detectedPriceCents,
        liveCurrency: CurrencyUnit = EUR,
        liveAddedToCartAt: DateTime = cartAddedAt,
        brandToken: Token<BRAND> = this.brandToken,
        signalProductToken: Token<PRODUCT>? = null,
    ): CartMarkdownLiveCartItem {
        val liveItem = CartMarkdownLiveCartItem(
            cartItemToken = Token.generate<CART_ITEM>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            brandToken = brandToken,
            brandName = "Acme Goods",
            addedToCartAt = liveAddedToCartAt,
            liveWholesalePrice = moneyOf(livePriceCents, liveCurrency),
        )
        givenSignal(
            retailerToken = retailerToken,
            productOptionToken = liveItem.productOptionToken,
            value = signalValue(detectedAt = now).copy(
                cartAddPriceCents = cartAddPriceCents,
                currentPriceCents = detectedPriceCents,
                savingsCents = savingsCents,
                cartItemToken = liveItem.cartItemToken,
                productToken = signalProductToken ?: liveItem.productToken,
                brandToken = brandToken,
            ),
        )
        liveItems = liveItems + liveItem
        return liveItem
    }

    private fun givenSignal(
        retailerToken: Token<RETAILER>,
        detectedAt: DateTime = now,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        value: CartMarkdownSignalValue = signalValue(detectedAt),
    ) {
        dynamoDBClient.putItem(
            tableName = provider.getTableName(),
            key = DynamoDBKey(
                partition = RETAILER_TOKEN to retailerToken.id,
                sort = PRODUCT_OPTION_TOKEN to productOptionToken.id,
            ),
            attributes = provider.convertToDynamoDBAttributes(value),
        )
    }

    private fun signalValue(detectedAt: DateTime): CartMarkdownSignalValue {
        return CartMarkdownSignalValue(
            priceCurrency = EUR,
            cartAddPriceCents = 6000,
            currentPriceCents = 5000,
            savingsCents = 1000,
            cartToken = Token.generate<CART>(),
            cartItemToken = Token.generate<CART_ITEM>(),
            productToken = Token.generate<PRODUCT>(),
            brandToken = brandToken,
            cartAddedAt = cartAddedAt,
            dropDetectedAt = cartAddedAt.plusDays(1),
            detectedAt = detectedAt,
        )
    }
}
