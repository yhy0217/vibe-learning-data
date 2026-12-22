package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.ShippingCostAddressFixture
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.PreorderShipmentConsolidation
import com.faire.carts.v2.PreorderShipmentConsolidationFactory
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.dates.BusinessDaysCalculator
import com.faire.dates.NoopBusinessDaysDataLoader
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.orders.brand_orders.CoreBrandOrderSetting.AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.ABOVE_MAXIMUM
import com.faire.proto.carts.BrandCartV2.State.BELOW_MINIMUM
import com.faire.proto.carts.BrandCartV2.State.ON_VACATION
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.CartItem
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URLDecoder
import kotlin.text.Charsets.UTF_8

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val RETAILER_ADDRESS = ShippingCostAddressFixture.create()
private val BRAND_ADDRESS = ShippingCostAddressFixture.create()
private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ShipmentGroupFactoryTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CartsLocalizationModule)
            install(FakeAmazonDynamoDbModule())
            install(CartsDateFormatterModule)
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(ActionScopedLocaleKeyModule())
            install(StringTranslatorModule)
            install(FakeCaffeineProviderModule())
            install(FaireExecutorsModule())
            install(NoOpMetricsModule)
            install(FakeMysqlModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(NoopEventPublisherModule)
            install(TestClockModule())
            install(ActionScopedHttpServletRequestModule)
            install(ActionScopedRequestInformationModule)

            bind<ShippingTimeRangeEstimator>().toInstance(shippingTimeRangeEstimator)
            bind<BusinessDaysCalculator.BusinessDaysDataLoader>().toInstance(NoopBusinessDaysDataLoader)
        }
    }

    @Inject
    private lateinit var shipmentGroupFactory: ShipmentGroupFactory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    @Inject
    private lateinit var preorderShipmentConsolidationFactory: PreorderShipmentConsolidationFactory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val itemPrices = mutableMapOf<Token<CART_ITEM>, CartItemPriceInfo>()

    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @BeforeEach
    fun setup() {
        every { shippingTimeRangeEstimator.getShippingTimeRangeEstimate(BRAND_ADDRESS, RETAILER_ADDRESS, RETAILER_TOKEN) } returns
            ShippingTimeEstimate(0, 7)
        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(any(), any(), any(), BRAND_ADDRESS, RETAILER_ADDRESS, RETAILER_TOKEN)
        } returns clock.currentDateTime().let { DateTimeRange(it, it.plusDays(7)) }
    }

    @Test
    fun `an in-stock group is titled by lead time and lists merged preorder items`() {
        val inStockItem = CartItemFixture.create(brandToken = brandToken)
        val mergedPreorderItem = preorderItem(shipInDays = 3, windowDays = 0)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(inStockItem, mergedPreorderItem))

        val shipmentGroup = shipmentGroupFactory.createInStockShipmentGroup(
            context = context(brandCart),
            regularItems = listOf(inStockItem),
            mergedPreorderItems = listOf(mergedPreorderItem),
        )

        assertThat(shipmentGroup?.title).isEqualTo("Ships ASAP")
        assertThat(shipmentGroup?.cartItemTokens).containsExactly(inStockItem.token, mergedPreorderItem.token)
        assertThat(shipmentGroup?.expectedShipWindowDays).isNull()
        assertThat(shipmentGroup?.estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-8")
        assertThat(shipmentGroupFactory.createInStockShipmentGroup(context(brandCart), listOf(), listOf())).isNull()
    }

    @Test
    fun `a bucket group is dated by its identifying item`() {
        val preorderItem = preorderItem(shipInDays = 3, windowDays = 5)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(preorderItem))

        val shipmentGroup = shipmentGroupFactory.createShipmentGroup(
            context = context(brandCart),
            bucket = ShipmentBucket(
                groupName = "Ships Jan 4",
                isPreorder = true,
                isFaireSourceLeadTime = false,
                isFaireSourceCustomLeadTime = false,
                identifyingCartItem = preorderItem,
                items = listOf(preorderItem),
            ),
        )

        assertThat(shipmentGroup.title).isEqualTo("Ships Jan 4")
        assertThat(shipmentGroup.expectedShipDate).isEqualTo(preorderItem.expectedShipDate)
        assertThat(shipmentGroup.expectedShipWindowDays).isEqualTo(5L)
        assertThat(shipmentGroup.estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 4-16")
    }

    @Test
    fun `some shipments above minimum are labeled in order and only those check out`() {
        val shipmentGroups = createShipmentGroups(inStockItem(subtotal = 225_00L), pricedPreorderItem(subtotal = 150_00L))

        assertThat(shipmentGroups.map { it.summary() }).containsExactly(
            Summary("Shipment 1 of 2", "Shipment 1", amountBelowMinimum = -25_00L, subtotal = 225_00L, isCheckoutEligible = true),
            Summary("Shipment 2 of 2", "Shipment 2", amountBelowMinimum = 50_00L, subtotal = 150_00L, isCheckoutEligible = false),
        )
        assertThat(shipmentGroups.map { it.minimumOrderAmount }).containsOnly(moneyOf(200_00L, USD))
        assertThat(shipmentGroups.mapNotNullToSet { it.identifier }).hasSize(2)
    }

    @Test
    fun `each shipment links to the brand page filtered to its ship date`() {
        val preorderItem = pricedPreorderItem(subtotal = 150_00L)
        val shipDate = DateTime(preorderItem.expectedShipDate!!, DateTimeZone.UTC).toLocalDate()

        val shipmentGroups = createShipmentGroups(inStockItem(subtotal = 225_00L), preorderItem)

        assertThat(shipmentGroups.map { it.shopMoreUrl?.let { url -> URLDecoder.decode(url, UTF_8) } }).containsExactly(
            "/brand/${brandToken.id}?filters=ship_date:now&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            "/brand/${brandToken.id}?filters=ship_date:$shipDate&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
        )
        assertThat(shipmentGroups.map { it.shopMoreLabel }).containsExactly(
            "Shop more items that ship ASAP",
            "Shop more items that ship Jan 31",
        )
    }

    @Test
    fun `a started preorder shipment is titled with its shop-more date`() {
        val startedPreorderItem = preorderItem(shipInDays = -5, windowDays = 20).withPrice(150_00L, 150_00L)

        val shipmentGroup = createShipmentGroups(
            inStockItem(subtotal = 225_00L),
            startedPreorderItem,
            useSimplifiedShipmentFormatting = true,
        ).single { it.isPreorder == true }

        assertThat(shipmentGroup.title).isEqualTo("Ships Jan 1")
        assertThat(shipmentGroup.shopMoreLabel).isEqualTo("Shop more items that ship Jan 1")
    }

    @Test
    fun `groups outside per-shipment minimums have no shop-more link`() {
        val inStockItem = CartItemFixture.create(brandToken = brandToken)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(inStockItem))

        val shipmentGroup = shipmentGroupFactory.createInStockShipmentGroup(context(brandCart), listOf(inStockItem), listOf())

        with(shipmentGroup!!) {
            assertThat(shopMoreUrl).isNull()
            assertThat(shopMoreLabel).isNull()
        }
    }

    @Test
    fun `all shipments under minimum check out nothing`() {
        val shipmentGroups = createShipmentGroups(inStockItem(subtotal = 100_00L), pricedPreorderItem(subtotal = 150_00L))

        assertThat(shipmentGroups.map { it.isCheckoutEligible }).containsExactly(false, false)
    }

    @Test
    fun `all shipments above minimum check out every shipment`() {
        val shipmentGroups = createShipmentGroups(inStockItem(subtotal = 200_00L), pricedPreorderItem(subtotal = 300_00L))

        assertThat(shipmentGroups.map { it.isCheckoutEligible }).containsExactly(true, true)
    }

    @Test
    fun `a single shipment carries no per-shipment fields`() {
        val shipmentGroup = createShipmentGroups(pricedPreorderItem(subtotal = 250_00L)).single()

        assertThat(shipmentGroup.summary()).isEqualTo(noShipmentFields())
        assertThat(shipmentGroup.identifier).isNull()
        assertThat(shipmentGroup.shopMoreLabel).isNull()
        assertThat(shipmentGroup.shopMoreUrl).isNull()
        assertThat(shipmentGroup.minimumOrderAmount).isNull()
        assertThat(shipmentGroup.subtotalBeforeDiscounts).isNull()
    }

    @Test
    fun `a single in-stock shipment carries no per-shipment fields`() {
        val shipmentGroup = createShipmentGroups(inStockItem(subtotal = 100_00L)).single()

        assertThat(shipmentGroup.summary()).isEqualTo(noShipmentFields())
        assertThat(shipmentGroup.shopMoreLabel).isNull()
        assertThat(shipmentGroup.shopMoreUrl).isNull()
    }

    @Test
    fun `a blocked brand checks out no shipment`() {
        val shipmentGroups = createShipmentGroups(
            inStockItem(subtotal = 300_00L),
            pricedPreorderItem(subtotal = 300_00L),
            brandState = ON_VACATION,
        )

        assertThat(shipmentGroups.map { it.isCheckoutEligible }).containsExactly(false, false)
    }

    @Test
    fun `a brand cart over the brand maximum checks out no shipment`() {
        val shipmentGroups = createShipmentGroups(
            inStockItem(subtotal = 300_00L),
            pricedPreorderItem(subtotal = 300_00L),
            brandState = ABOVE_MAXIMUM,
        )

        assertThat(shipmentGroups.map { it.isCheckoutEligible }).containsExactly(false, false)
    }

    @Test
    fun `subtotal before discounts is set only when the shipment is discounted`() {
        val shipmentGroups = createShipmentGroups(
            inStockItem(subtotal = 200_00L, subtotalBeforeDiscounts = 250_00L),
            pricedPreorderItem(subtotal = 200_00L),
        )

        assertThat(shipmentGroups.map { it.subtotalBeforeDiscounts }).containsExactly(moneyOf(250_00L, USD), null)
    }

    @Test
    fun `the identifier stays the same when a later-ending item joins the shipment`() {
        val item = pricedPreorderItem(subtotal = 200_00L)
        val laterEndingItem = pricedPreorderItem(subtotal = 10_00L, windowDays = 30)

        val inStockItem = inStockItem(subtotal = 200_00L)

        val identifier = createShipmentGroups(inStockItem, item).last().identifier

        assertThat(identifier).isNotNull()
        assertThat(createShipmentGroups(inStockItem, item, laterEndingItem).last().identifier).isEqualTo(identifier)
    }

    @Test
    fun `an in-stock shipment is dated by its latest future ship date`() {
        val shipmentGroup = createShipmentGroups(
            backorderItem(shipInDays = 20),
            inStockItem(subtotal = 100_00L),
            backorderItem(shipInDays = 10),
        ).single()

        assertThat(shipmentGroup.estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 21-28")
    }

    @Test
    fun `an in-stock shipment ignores item windows and ships no earlier than the requested date`() {
        val requestedShipDate = clock.currentDateTime().plusDays(5).millis

        val laterBackorder = createShipmentGroups(
            backorderItem(shipInDays = 20, windowDays = 10),
            requestedShipDate = requestedShipDate,
            useSimplifiedShipmentFormatting = true,
        ).single()
        val earlierBackorder = createShipmentGroups(
            backorderItem(shipInDays = 3, windowDays = 10),
            requestedShipDate = requestedShipDate,
            useSimplifiedShipmentFormatting = true,
        ).single()

        assertThat(laterBackorder.title).isEqualTo("Ships Jan 21")
        assertThat(laterBackorder.estimatedGetByDateRangeFormatted).isEqualTo("Est. delivery Jan 21-28")
        assertThat(earlierBackorder.title).isEqualTo("Ships Jan 6")
        assertThat(earlierBackorder.estimatedGetByDateRangeFormatted).isEqualTo("Est. delivery Jan 6-13")
    }

    @Test
    fun `an in-stock shipment with only past ship dates is dated by the brand lead time`() {
        val endedPreorderItem = preorderItem(shipInDays = -30, windowDays = 7).withPrice(100_00L, 100_00L)

        val shipmentGroup = createShipmentGroups(inStockItem(subtotal = 100_00L), endedPreorderItem).single()

        assertThat(shipmentGroup.isPreorder).isFalse()
        assertThat(shipmentGroup.estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-8")
    }

    private fun createShipmentGroups(
        vararg cartItems: CartItem,
        brandState: BrandCartV2.State = BELOW_MINIMUM,
        requestedShipDate: Long? = null,
        useSimplifiedShipmentFormatting: Boolean = false,
        consolidation: PreorderShipmentConsolidation? = null,
    ): List<ShipmentGroup> {
        val minimumAmount = moneyOf(200_00L, USD)
        val shipments = brandCartShipmentsCalculator.calculate(
            cartItems = cartItems.toList(),
            itemPrices = itemPrices,
            minimumAmount = minimumAmount,
            currency = USD,
            preorderConsolidation = consolidation,
        )
        val itemsByToken = cartItems.associateBy { it.token!!.toToken<CART_ITEM>() }
        return shipmentGroupFactory.createShipmentGroups(
            context = context(
                brandCart = BrandCartFixture.create(
                    token = brandCartToken,
                    brandToken = brandToken,
                    items = cartItems.toList(),
                    requestedShipDate = requestedShipDate,
                ),
                useSimplifiedShipmentFormatting = useSimplifiedShipmentFormatting,
            ),
            brandStats = BrandStatsFixture.create(minimumAmount = minimumAmount, brandState = brandState, shipments = shipments),
            itemsByShipment = shipments.shipments.map { shipment -> shipment to shipment.cartItemTokens.map(itemsByToken::getValue) },
        )
    }

    @Test
    fun `a preorder merged into the in-stock shipment keeps the in-stock title and dates`() {
        val inStockItem = inStockItem(subtotal = 150_00L)
        val mergedPreorderItem = preorderItem(shipInDays = 5, windowDays = 2).withPrice(100_00L, 100_00L)
        val mergedShipDate = DateTime(mergedPreorderItem.expectedShipDate!!, DateTimeZone.UTC).toLocalDate()

        val shipmentGroups = createShipmentGroups(
            inStockItem,
            mergedPreorderItem,
            pricedPreorderItem(subtotal = 50_00L),
            consolidation = consolidation(),
        )

        with(shipmentGroups.first()) {
            assertThat(isPreorder).isFalse()
            assertThat(title).isEqualTo("Ships ASAP")
            assertThat(expectedShipDate).isNull()
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-8")
            assertThat(cartItemTokens).containsExactly(inStockItem.token, mergedPreorderItem.token)
            assertThat(subtotal).isEqualTo(moneyOf(250_00L, USD))
            assertThat(isCheckoutEligible).isTrue()
            assertThat(shopMoreLabel).isEqualTo("Shop more items for this shipment")
            assertThat(URLDecoder.decode(shopMoreUrl, UTF_8)).isEqualTo(
                "/brand/${brandToken.id}?filters=ship_date:now,ship_date:$mergedShipDate&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            )
        }
    }

    @Test
    fun `a preorder cluster takes its latest member's date and links to every member's ship date`() {
        val earlier = preorderItem(shipInDays = 30, windowDays = 14).withPrice(100_00L, 100_00L)
        val later = preorderItem(shipInDays = 33, windowDays = 14).withPrice(100_00L, 100_00L)
        val earlierShipDate = DateTime(earlier.expectedShipDate!!, DateTimeZone.UTC).toLocalDate()
        val laterShipDate = DateTime(later.expectedShipDate!!, DateTimeZone.UTC).toLocalDate()

        val shipmentGroups = createShipmentGroups(
            inStockItem(subtotal = 100_00L),
            later,
            earlier,
            consolidation = consolidation(),
        )

        with(shipmentGroups.last()) {
            assertThat(isPreorder).isTrue()
            assertThat(cartItemTokens).containsExactlyInAnyOrder(earlier.token, later.token)
            assertThat(expectedShipDate).isEqualTo(later.expectedShipDate)
            assertThat(shopMoreLabel).isEqualTo("Shop more items for this shipment")
            assertThat(URLDecoder.decode(shopMoreUrl, UTF_8)).isEqualTo(
                "/brand/${brandToken.id}?filters=ship_date:$earlierShipDate,ship_date:$laterShipDate&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            )
        }
    }

    private fun backorderItem(shipInDays: Int, windowDays: Long = 0): CartItem {
        return CartItemFixture.create(
            brandToken = brandToken,
            expectedShipDate = clock.currentDateTime().plusDays(shipInDays).millis,
            expectedShipWindowDays = windowDays,
        ).withPrice(100_00L, 100_00L)
    }

    private fun inStockItem(subtotal: Long, subtotalBeforeDiscounts: Long = subtotal): CartItem {
        return CartItemFixture.create(brandToken = brandToken).withPrice(subtotal, subtotalBeforeDiscounts)
    }

    private fun pricedPreorderItem(subtotal: Long, windowDays: Long = 14): CartItem {
        return preorderItem(shipInDays = 30, windowDays = windowDays).withPrice(subtotal, subtotal)
    }

    private fun CartItem.withPrice(subtotal: Long, subtotalBeforeDiscounts: Long): CartItem {
        itemPrices[token!!.toToken()] = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(subtotalBeforeDiscounts, USD),
            discountedTotalItemPrice = moneyOf(subtotal, USD),
        )
        return this
    }

    private fun preorderItem(shipInDays: Int, windowDays: Long): CartItem {
        return CartItemFixture.create(
            brandToken = brandToken,
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(shipInDays).millis,
            expectedShipWindowDays = windowDays,
        )
    }

    private fun ShipmentGroup.summary() = Summary(
        orderLabel = orderLabelFormatted,
        shortLabel = shortLabelFormatted,
        amountBelowMinimum = amountBelowMinimum?.amountCents,
        subtotal = subtotal?.amountCents,
        isCheckoutEligible = isCheckoutEligible,
    )

    private fun noShipmentFields(): Summary =
        Summary(orderLabel = null, shortLabel = null, amountBelowMinimum = null, subtotal = null, isCheckoutEligible = null)

    private data class Summary(
        val orderLabel: String?,
        val shortLabel: String?,
        val amountBelowMinimum: Long?,
        val subtotal: Long?,
        val isCheckoutEligible: Boolean?,
    )

    private fun context(brandCart: BrandCart, useSimplifiedShipmentFormatting: Boolean = false): ShipmentGroupContext {
        return shipmentGroupFactory.createContext(
            brandCart = brandCart,
            brand = CartBrandFixture.create(token = brandToken, shipsFromAddress = BRAND_ADDRESS),
            retailer = CartRetailerFixture.create(token = RETAILER_TOKEN, bestLocation = RETAILER_ADDRESS),
            retailerShipToAddress = ResolvedRetailerShipToAddress(RETAILER_ADDRESS),
            cartProductLeadTimes = mapOf(),
            useSimplifiedShipmentFormatting = useSimplifiedShipmentFormatting,
        )
    }

    private fun consolidation(): PreorderShipmentConsolidation {
        settingsMutator.writeSingleValue(AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914, true)
        return preorderShipmentConsolidationFactory.create(
            retailerToken = RETAILER_TOKEN,
            shipsFrom = null,
            upperBoundLeadTimeDays = 3L,
            leadTimeDays = null,
        )
    }
}
