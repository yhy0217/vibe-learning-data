package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.ShippingCostAddressFixture
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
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
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.dates.BusinessDaysCalculator
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.orders.brand_orders.CoreBrandOrderSetting.AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914
import com.faire.persistence.FakeMysqlModule
import com.faire.product.LeadTimeBounds
import com.faire.proto.carts.BrandCart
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
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The cart's half of preorder auto-consolidation. Checkout's
 * `BrandOrderFulfillmentStrategyAndShippingWindowSplitter` merges the same shipments through the same
 * `PreorderConsolidationResolver`, so every expectation here should hold of the brand orders a
 * retailer ends up with -- that agreement is the point of the feature.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ShipmentGroupsConsolidationTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()
    private val businessDaysCalculator = mockk<BusinessDaysCalculator>()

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
            install(TestSessionDataProviderModule())

            bind<ShippingTimeRangeEstimator>().toInstance(shippingTimeRangeEstimator)
            bind<BusinessDaysCalculator>().toInstance(businessDaysCalculator)
        }
    }

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var shipmentGroupsProducer: ShipmentGroupsProducer

    @Inject
    private lateinit var clock: TestClock

    private val retailerToken = Token.generate<RETAILER>()
    private val retailerAddress = ShippingCostAddressFixture.create()
    private val brandAddress = ShippingCostAddressFixture.create()
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        every { shippingTimeRangeEstimator.getShippingTimeRangeEstimate(brandAddress, retailerAddress, retailerToken) } returns
            ShippingTimeEstimate(0, 7)
        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(any(), any(), any(), brandAddress, retailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it, it.plusDays(7)) }
        // Treating every calendar day as a business day keeps the brand's in-stock ship date a plain
        // offset from today, so each case can say exactly how far its preorders sit from it.
        every { businessDaysCalculator.advanceBusinessDays(any(), any(), any()) } answers {
            firstArg<LocalDate>().plusDays(thirdArg<Int>())
        }

        sessionDataProvider.setRetailerUser()
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        settingsMutator.writeSingleValue(AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914, true)
    }

    @Test
    fun `an in-stock item and two nearby preorders become one shipment`() {
        val inStockItem = createInStockItem()
        val earlierPreorder = createPreorderItem(shipsInDays = 17)
        val laterPreorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, earlierPreorder, laterPreorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups).hasSize(1)
        assertThat(shipmentGroups.single().cartItemTokens).containsExactlyInAnyOrder(
            inStockItem.token,
            earlierPreorder.token,
            laterPreorder.token,
        )
    }

    @Test
    fun `the same cart still shows three shipments when auto-consolidation is disabled`() {
        settingsMutator.writeSingleValue(AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914, false)
        val inStockItem = createInStockItem()
        val earlierPreorder = createPreorderItem(shipsInDays = 17)
        val laterPreorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, earlierPreorder, laterPreorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups).hasSize(3)
        assertThat(shipmentGroups.map { it.cartItemTokens.single() }).containsExactly(
            inStockItem.token,
            earlierPreorder.token,
            laterPreorder.token,
        )
    }

    @Test
    fun `a merged shipment keeps the in-stock lead time rather than adopting a preorder window`() {
        val inStockItem = createInStockItem()
        val preorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, preorder),
            brandLeadTimeDays = 21,
        )

        with(shipmentGroups.single()) {
            assertThat(title).isEqualTo("Ships within 21 days")
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(isPreorder).isFalse()
        }
    }

    @Test
    fun `a preorder beyond the threshold from the in-stock ship date stays its own shipment`() {
        val inStockItem = createInStockItem()
        val preorder = createPreorderItem(shipsInDays = 30)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, preorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.map { it.cartItemTokens.single() })
            .containsExactly(inStockItem.token, preorder.token)
    }

    @Test
    fun `preorders too far from the in-stock ship date still merge with each other`() {
        val inStockItem = createInStockItem()
        val earlierPreorder = createPreorderItem(shipsInDays = 17)
        val laterPreorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, earlierPreorder, laterPreorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.first().cartItemTokens).containsExactly(inStockItem.token)
        with(shipmentGroups.last()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(earlierPreorder.token, laterPreorder.token)
            assertThat(isPreorder).isTrue()
            // The merged shipment is presented as its later half, so the cart never promises an
            // earlier arrival than the shipment can manage.
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(21))
            assertThat(title).isEqualTo("Ships in 21 days")
        }
    }

    @Test
    fun `an all-preorder cart merges its shipments with no in-stock shipment to merge into`() {
        val earlierPreorder = createPreorderItem(shipsInDays = 17)
        val laterPreorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(earlierPreorder, laterPreorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups.single().cartItemTokens)
            .containsExactlyInAnyOrder(earlierPreorder.token, laterPreorder.token)
    }

    @Test
    fun `a preorder only joins a shipment within the threshold of that shipment's earliest preorder`() {
        val day0Preorder = createPreorderItem(shipsInDays = 20)
        val day6Preorder = createPreorderItem(shipsInDays = 26)
        val day12Preorder = createPreorderItem(shipsInDays = 32)

        val shipmentGroups = getShipmentGroups(
            items = listOf(day0Preorder, day6Preorder, day12Preorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.first().cartItemTokens)
            .containsExactlyInAnyOrder(day0Preorder.token, day6Preorder.token)
        assertThat(shipmentGroups.last().cartItemTokens).containsExactly(day12Preorder.token)
        assertThat(shipmentGroups.first().expectedShipDate?.toDateTime())
            .isEqualTo(clock.currentDateTime().plusDays(26))
    }

    @Test
    fun `an unselected preorder never anchors a cluster of selected preorders`() {
        val unselectedDay0Preorder = createPreorderItem(shipsInDays = 20).copy(selected = false)
        val day6Preorder = createPreorderItem(shipsInDays = 26)
        val day12Preorder = createPreorderItem(shipsInDays = 32)

        val shipmentGroups = getShipmentGroups(
            items = listOf(unselectedDay0Preorder, day6Preorder, day12Preorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.first().cartItemTokens).containsExactly(unselectedDay0Preorder.token)
        with(shipmentGroups.last()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(day6Preorder.token, day12Preorder.token)
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(32))
        }
    }

    @Test
    fun `an unselected preorder within a selected cluster's span joins it without changing its date`() {
        val earlierPreorder = createPreorderItem(shipsInDays = 20)
        val unselectedPreorder = createPreorderItem(shipsInDays = 23).copy(selected = false)
        val laterPreorder = createPreorderItem(shipsInDays = 26)

        val shipmentGroups = getShipmentGroups(
            items = listOf(earlierPreorder, unselectedPreorder, laterPreorder),
            brandLeadTimeDays = 3,
        )

        with(shipmentGroups.single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(
                earlierPreorder.token,
                unselectedPreorder.token,
                laterPreorder.token,
            )
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(26))
        }
    }

    @Test
    fun `an unselected preorder later than every selected cluster stays its own shipment`() {
        val earlierPreorder = createPreorderItem(shipsInDays = 20)
        val laterPreorder = createPreorderItem(shipsInDays = 23)
        val unselectedPreorder = createPreorderItem(shipsInDays = 26).copy(selected = false)

        val shipmentGroups = getShipmentGroups(
            items = listOf(earlierPreorder, laterPreorder, unselectedPreorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
        with(shipmentGroups.first()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(earlierPreorder.token, laterPreorder.token)
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(23))
        }
        assertThat(shipmentGroups.last().cartItemTokens).containsExactly(unselectedPreorder.token)
    }

    @Test
    fun `a selected preorder stays on its own date when every in-stock item is unselected`() {
        val unselectedInStockItem = createInStockItem().copy(selected = false)
        val preorder = createPreorderItem(shipsInDays = 21)

        val shipmentGroups = getShipmentGroups(
            items = listOf(unselectedInStockItem, preorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.first().cartItemTokens).containsExactly(unselectedInStockItem.token)
        with(shipmentGroups.last()) {
            assertThat(cartItemTokens).containsExactly(preorder.token)
            assertThat(isPreorder).isTrue()
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(21))
        }
    }

    @Test
    fun `an unselected preorder near the in-stock ship date still shows inside the in-stock shipment`() {
        val inStockItem = createInStockItem()
        val unselectedPreorder = createPreorderItem(shipsInDays = 21).copy(selected = false)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, unselectedPreorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups.single().cartItemTokens)
            .containsExactlyInAnyOrder(inStockItem.token, unselectedPreorder.token)
    }

    @Test
    fun `preorders further apart than the threshold stay separate shipments`() {
        val earlierPreorder = createPreorderItem(shipsInDays = 17)
        val laterPreorder = createPreorderItem(shipsInDays = 40)

        val shipmentGroups = getShipmentGroups(
            items = listOf(earlierPreorder, laterPreorder),
            brandLeadTimeDays = 21,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.map { it.cartItemTokens.single() })
            .containsExactly(earlierPreorder.token, laterPreorder.token)
    }

    @Test
    fun `a brand with no lead time on file has no in-stock ship date to consolidate against`() {
        val inStockItem = createInStockItem()
        val preorder = createPreorderItem(shipsInDays = 3)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, preorder),
            brandLeadTimeDays = null,
        )

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.map { it.cartItemTokens.single() })
            .containsExactly(inStockItem.token, preorder.token)
    }

    @Test
    fun `a preorder ship window is measured from its end`() {
        val inStockItem = createInStockItem()
        // Starts 10 days out, which would be within the threshold, but runs until day 25.
        val preorder = createPreorderItem(shipsInDays = 10, shipWindowDays = 15)

        val shipmentGroups = getShipmentGroups(
            items = listOf(inStockItem, preorder),
            brandLeadTimeDays = 3,
        )

        assertThat(shipmentGroups).hasSize(2)
    }

    private fun createInStockItem(): CartItem {
        return CartItemFixture.create(
            brandToken = brandToken,
            groupName = "Ships ASAP",
            expectedShipDate = null,
        )
    }

    private fun createPreorderItem(shipsInDays: Int, shipWindowDays: Long = 0L): CartItem {
        return CartItemFixture.create(
            brandToken = brandToken,
            groupName = "Ships in $shipsInDays days",
            expectedShipDate = clock.currentDateTime().plusDays(shipsInDays).millis,
            expectedShipWindowDays = shipWindowDays,
            preordered = true,
        )
    }

    private fun getShipmentGroups(items: List<CartItem>, brandLeadTimeDays: Long?): List<ShipmentGroup> {
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = items)
        val cartBrand = CartBrandFixture.create(
            token = brandToken,
            shipsFromAddress = brandAddress,
            lowerBoundLeadTimeDays = brandLeadTimeDays,
            upperBoundLeadTimeDays = brandLeadTimeDays,
        )
        val products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = items.associate { cartItem ->
            val productToken = cartItem.productToken!!.toToken<PRODUCT>()
            productToken to CartProductForCartRetrievalFixture.create(token = productToken)
        }
        val productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> = items.associate { cartItem ->
            val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
            productOptionToken to CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)
        }

        return shipmentGroupsProducer.produces(
            retailer = CartRetailerFixture.create(token = retailerToken, bestLocation = retailerAddress),
            retailerShipToAddress = ResolvedRetailerShipToAddress(retailerAddress),
            cartBrands = mapOf<Token<BRAND>, CartBrand>(brandToken to cartBrand),
            brandCarts = listOf<BrandCart>(brandCart),
            products = products,
            productOptions = productOptions,
            cartProductLeadTimes = mapOf<Token<PRODUCT>, LeadTimeBounds>(),
            isFaireSourceEligibleRetailer = false,
            openSizingStyleKeys = OpenSizingStyleKeys(productOptions.mapValues { it.value.styleName }),
            brandStatsByBrandToken = mapOf(),
        ).getValue(brandToken)
    }
}
