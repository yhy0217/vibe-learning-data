package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.ShippingCostAddressFixture
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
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
import com.faire.core.money.moneyOf
import com.faire.core.protos.getIdentifyingCartItem
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.dates.BusinessDaysCalculator
import com.faire.dates.NoopBusinessDaysDataLoader
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.FakeMysqlModule
import com.faire.product.LeadTimeBounds
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.CartItem
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.StateOrProvince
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ShipmentGroupsProducerTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()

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
            bind<BusinessDaysCalculator.BusinessDaysDataLoader>().toInstance(NoopBusinessDaysDataLoader)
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

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val retailerToken = Token.generate<RETAILER>()
    private val retailerAddress = ShippingCostAddressFixture.create()
    private val brandAddress = ShippingCostAddressFixture.create()

    @BeforeEach
    fun setup() {
        setShippingTimeEstimate(lowerBoundDays = 0, upperBoundDays = 7)
        sessionDataProvider.setRetailerUser()
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
    }

    @Test
    fun `empty state is handled`() {
        assertThat(getShipmentGroups(listOf())).isEmpty()
    }

    @Test
    fun `estimated get by date uses brand's lead time when cart items do not have expected ship date`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = null) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val shipmentGroups = getShipmentGroups(listOf(brandCart))
        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrderElementsOf(cartItems.map { it.token })
            assertThat(title).isEqualTo("Ships ASAP")
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-8")
        }
    }

    @Test
    fun `estimated get by date uses shipping group's expected ship date when cart items have expected ship date`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = 5) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val shipmentGroups = getShipmentGroups(listOf(brandCart))
        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrderElementsOf(cartItems.map { it.token })
            assertThat(title).isEqualTo("Ships in 5 days")
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(5))
            assertThat(expectedShipWindowDays).isEqualTo(0L)
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 6-13")
        }
    }

    @Test
    fun `estimated get by date upper bound uses ship window days and shipping time estimate upper bound`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 5) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val shipmentGroups = getShipmentGroups(listOf(brandCart))
        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrderElementsOf(cartItems.map { it.token })
            assertThat(title).isEqualTo("Ships in 3-8 days")
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(3))
            assertThat(expectedShipWindowDays).isEqualTo(5L)
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 4-16")
        }
    }

    @Test
    fun `estimated get by date uses requested ship date if present and after expected ship date`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = 2) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems, requestedShipDate = now.plusDays(1).millis)

        val shipmentGroupsUsingExpectedShipDate = getShipmentGroups(listOf(brandCart))
        assertThat(shipmentGroupsUsingExpectedShipDate).hasSize(1)
        assertThat(shipmentGroupsUsingExpectedShipDate.getValue(brandToken).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 3-10") // requested ship date before expected ship date -> use expected ship date

        val shipmentGroupsWithoutRequestedShipDate = getShipmentGroups(listOf(brandCart.copy(requestedShipDate = now.plusDays(3).millis)))
        assertThat(shipmentGroupsWithoutRequestedShipDate).hasSize(1)
        assertThat(shipmentGroupsWithoutRequestedShipDate.getValue(brandToken).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 4-11") // requested ship date after expected ship date -> use requested ship date
    }

    @Test
    fun `estimated get by date uses shipping window if updated`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = 1) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        setShippingTimeEstimate(lowerBoundDays = 2, upperBoundDays = 3)
        val shipmentGroups = getShipmentGroups(listOf(brandCart))
        assertThat(shipmentGroups).hasSize(1)
        assertThat(shipmentGroups.getValue(brandToken).single().estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 4-5")
    }

    @Test
    fun `estimated get by date is correct by group`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(3) { createCartItem(expectedShipDateDays = it.takeUnless { it == 0 }) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        with(shipmentGroups.single { it.cartItemTokens.single() == cartItems[0].token }) {
            assertThat(title).isEqualTo("Ships ASAP")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-8")
        }

        with(shipmentGroups.single { it.cartItemTokens.single() == cartItems[1].token }) {
            assertThat(title).isEqualTo("Ships in 1 day")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 2-9")
        }

        with(shipmentGroups.single { it.cartItemTokens.single() == cartItems[2].token }) {
            assertThat(title).isEqualTo("Ships in 2 days")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 3-10")
        }
    }

    @Test
    fun `estimated get by date is correct by brand`() {
        val brandTokens = List(3) { Token.generate<BRAND>() }
        val brandCarts = brandTokens.map { brandToken ->
            BrandCartFixture.create(brandToken = brandToken, items = listOf(createCartItem(expectedShipDateDays = 1)))
        }
        val brands = brandTokens.associateWith { brandToken ->
            CartBrandFixture.create(token = brandToken, shipsFromAddress = ShippingCostAddressFixture.create())
        }

        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = brands.getValue(brandTokens[0]).shipsFromAddress,
                address2 = retailerAddress,
                retailerToken = retailerToken,
            )
        } returns ShippingTimeEstimate(1, 2)
        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = brands.getValue(brandTokens[1]).shipsFromAddress,
                address2 = retailerAddress,
                retailerToken = retailerToken,
            )
        } returns ShippingTimeEstimate(1, 3)
        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = brands.getValue(brandTokens[2]).shipsFromAddress,
                address2 = retailerAddress,
                retailerToken = retailerToken,
            )
        } returns ShippingTimeEstimate(2, 2)

        val shipmentGroups = getShipmentGroups(brandCarts, cartBrands = brands)

        assertThat(shipmentGroups.getValue(brandTokens[0]).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 3-4")

        assertThat(shipmentGroups.getValue(brandTokens[1]).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 3-5")

        assertThat(shipmentGroups.getValue(brandTokens[2]).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 4")
    }

    @Test
    fun `preordered cart items go in a separate shipment group even if they have the same ship date as other products`() {
        val brandToken = Token.generate<BRAND>()
        val nonPreorderCartItem = createCartItem(expectedShipDateDays = 5, expectedShipWindowDays = 2)
        val preorderCartItem = createCartItem(expectedShipDateDays = 5, expectedShipWindowDays = 2).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(nonPreorderCartItem, preorderCartItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(2)

        assertThat(shipmentGroups).allSatisfy { shipmentGroup ->
            with(shipmentGroup) {
                assertThat(title).isEqualTo("Ships in 5-7 days")
                assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(5))
                assertThat(expectedShipWindowDays).isEqualTo(2L)
                assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 6-15")
            }
        }

        assertThat(shipmentGroups.single { it.cartItemTokens.single() == nonPreorderCartItem.token }.isPreorder).isFalse()
        assertThat(shipmentGroups.single { it.cartItemTokens.single() == preorderCartItem.token }.isPreorder).isTrue()
    }

    @Test
    fun `uses retailerShipToAddress instead of retailer bestLocation when computing shipping time estimate`() {
        // Verifies that ShipmentGroupsProducer reads the retailer ship-to address from the
        // RetailerShipToAddress producer dependency (toggle-on path) rather than the legacy
        // CartRetailer.bestLocation field.
        val resolvedRetailerAddress = ShippingCostAddressFixture.create(state = StateOrProvince.USA_NY)
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { createCartItem(expectedShipDateDays = 1) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)
        val brand = CartBrandFixture.create(token = brandToken, shipsFromAddress = brandAddress)

        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = brandAddress,
                address2 = resolvedRetailerAddress,
                retailerToken = retailerToken,
            )
        } returns ShippingTimeEstimate(2, 4)
        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(any(), any(), any(), brandAddress, resolvedRetailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it.plusDays(2), it.plusDays(4)) }

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            retailerShipToAddress = ResolvedRetailerShipToAddress(resolvedRetailerAddress),
            cartBrands = mapOf(brandToken to brand),
        )

        assertThat(shipmentGroups.getValue(brandToken).single().estimatedGetByDateRangeFormatted)
            .isEqualTo("Estimated delivery Jan 4-6")
    }

    @Test
    fun `uses simplified shipment formatting when setting is enabled`() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, true)

        val brandToken = Token.generate<BRAND>()
        val shipDate = clock.currentDateTime().plusDays(5)
        val cartItem = CartItemFixture.create(
            groupName = "Ships February 1, 2016",
            expectedShipDate = shipDate.millis,
            expectedShipWindowDays = 0,
        )
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(cartItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart))

        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(title).isEqualTo("Ships Jan 6")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Est. delivery Jan 6-13")
        }
    }

    @Test
    fun `only positive quantity cart items create shipment groups`() {
        val brandToken = Token.generate<BRAND>()
        val activeCartItem = createCartItem(expectedShipDateDays = 5)
        val zeroQuantityCartItem = createCartItem(expectedShipDateDays = 5).copy(quantity = 0)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(activeCartItem, zeroQuantityCartItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.single()) {
            assertThat(cartItemTokens).containsExactly(activeCartItem.token)
            assertThat(cartItemTokens).doesNotContain(zeroQuantityCartItem.token)
        }
    }

    @Test
    fun `faire source custom lead-time item forms its own group while non-deviating item stays in program group`() {
        val brandToken = Token.generate<BRAND>()
        val programGroupName = "Fulfilled by Faire in 3 days"
        val customGroupName = "Ships in 5-9 days"

        val programItem = CartItemFixture.create(
            brandToken = brandToken,
            expectedShipDate = null,
            groupName = programGroupName,
        )
        val customItem = CartItemFixture.create(
            brandToken = brandToken,
            expectedShipDate = null,
            groupName = customGroupName,
        ).copy(faireSourceCustomLeadTime = true)

        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            items = listOf(programItem, customItem),
            fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            isFaireSourceEligibleRetailer = true,
        ).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(2)

        with(shipmentGroups.single { it.cartItemTokens.single() == programItem.token }) {
            assertThat(title).isEqualTo(programGroupName)
            assertThat(isFaireSourceLeadTime).isTrue()
            assertThat(isFaireSourceCustomLeadTime).isFalse()
        }

        with(shipmentGroups.single { it.cartItemTokens.single() == customItem.token }) {
            assertThat(title).isEqualTo(customGroupName)
            assertThat(isFaireSourceLeadTime).isFalse()
            assertThat(isFaireSourceCustomLeadTime).isTrue()
        }
    }

    @Test
    fun `estimated get by date uses product lead time override instead of brand default when present`() {
        val brandToken = Token.generate<BRAND>()
        val cartItem = CartItemFixture.create(
            brandToken = brandToken,
            groupName = "stale per-item group name",
            expectedShipDate = null,
        )
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(cartItem))
        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 3L,
            shipsFromAddress = brandAddress,
        )
        val productToken = cartItem.productToken!!.toToken<PRODUCT>()

        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(10L, 14L, any(), brandAddress, retailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it.plusDays(10), it.plusDays(14)) }

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to brand),
            cartProductLeadTimes = mapOf(
                productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 10L, upperBoundLeadTimeDays = 14L),
            ),
        )

        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(title).isEqualTo("Ships in 10-14 days")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 11-15")
        }
    }

    @Test
    fun `estimated get by date covers the longest product lead time override in a mixed shipment group`() {
        val brandToken = Token.generate<BRAND>()
        val groupName = "Ships in 10-14 days"
        val overriddenItem = CartItemFixture.create(brandToken = brandToken, groupName = groupName, expectedShipDate = null)
        val defaultItem = CartItemFixture.create(brandToken = brandToken, groupName = groupName, expectedShipDate = null)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(overriddenItem, defaultItem))
        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 3L,
            shipsFromAddress = brandAddress,
        )

        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(10L, 14L, any(), brandAddress, retailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it.plusDays(10), it.plusDays(14)) }

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to brand),
            cartProductLeadTimes = mapOf(
                overriddenItem.productToken!!.toToken<PRODUCT>() to
                    LeadTimeBounds(lowerBoundLeadTimeDays = 10L, upperBoundLeadTimeDays = 14L),
            ),
        )

        with(shipmentGroups.getValue(brandToken).single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(overriddenItem.token, defaultItem.token)
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 11-15")
        }
    }

    @Test
    fun `regular items with different lead times are consolidated into a single shipment group`() {
        val brandToken = Token.generate<BRAND>()
        val fastItem = CartItemFixture.create(brandToken = brandToken, groupName = "Ships in 2-3 days", expectedShipDate = null)
        val slowItem = CartItemFixture.create(brandToken = brandToken, groupName = "Ships in 10-14 days", expectedShipDate = null)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(fastItem, slowItem))
        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 3L,
            shipsFromAddress = brandAddress,
        )

        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(10L, 14L, any(), brandAddress, retailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it.plusDays(10), it.plusDays(14)) }

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to brand),
            cartProductLeadTimes = mapOf(
                slowItem.productToken!!.toToken<PRODUCT>() to
                    LeadTimeBounds(lowerBoundLeadTimeDays = 10L, upperBoundLeadTimeDays = 14L),
            ),
        ).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(fastItem.token, slowItem.token)
            assertThat(title).isEqualTo("Ships in 10-14 days")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 11-15")
            assertThat(isPreorder).isFalse()
            assertThat(isFaireSourceLeadTime).isFalse()
            assertThat(isFaireSourceCustomLeadTime).isFalse()
        }
    }

    @Test
    fun `consolidated shipment group has no shipping window so free shipping threshold falls back to the brand cart`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { CartItemFixture.create(brandToken = brandToken, groupName = "Ships ASAP", expectedShipDate = null) }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.single()) {
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
        }
    }

    @Test
    fun `regular items carrying their own ship window are not consolidated`() {
        val brandToken = Token.generate<BRAND>()
        val earlyItem = createCartItem(expectedShipDateDays = 5)
        val lateItem = createCartItem(expectedShipDateDays = 9)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(earlyItem, lateItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.map { it.title }).containsExactly("Ships in 5 days", "Ships in 9 days")
    }

    @Test
    fun `consolidated shipment group delivery estimate uses the requested ship date`() {
        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { CartItemFixture.create(brandToken = brandToken, groupName = "Ships ASAP", expectedShipDate = null) }
        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            items = cartItems,
            requestedShipDate = clock.currentDateTime().plusDays(10).millis,
        )

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(1)
        assertThat(shipmentGroups.single().estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 11-18")
    }

    @Test
    fun `consolidated shipment group uses short date title under simplified formatting`() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, true)

        val brandToken = Token.generate<BRAND>()
        val cartItems = List(2) { CartItemFixture.create(brandToken = brandToken, groupName = "Ships ASAP", expectedShipDate = null) }
        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            items = cartItems,
            requestedShipDate = clock.currentDateTime().plusDays(5).millis,
        )

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups.single().title).isEqualTo("Ships Jan 6")
    }

    @Test
    fun `faire source custom lead-time items are excluded from consolidation`() {
        val brandToken = Token.generate<BRAND>()
        val regularItem = CartItemFixture.create(brandToken = brandToken, groupName = "Ships ASAP", expectedShipDate = null)
        val customItem = CartItemFixture.create(
            brandToken = brandToken,
            groupName = "Ships in 5-9 days",
            expectedShipDate = null,
        ).copy(faireSourceCustomLeadTime = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(regularItem, customItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(2)
        with(shipmentGroups.single { it.cartItemTokens.single() == customItem.token }) {
            assertThat(title).isEqualTo("Ships in 5-9 days")
            assertThat(isFaireSourceCustomLeadTime).isTrue()
        }
        assertThat(shipmentGroups.single { it.cartItemTokens.single() == regularItem.token }.isFaireSourceCustomLeadTime).isFalse()
    }

    @Test
    fun `consolidated group is sorted ahead of preorder groups`() {
        val brandToken = Token.generate<BRAND>()
        val regularItem = CartItemFixture.create(brandToken = brandToken, groupName = "Ships ASAP", expectedShipDate = null)
        val preorderItem = createCartItem(expectedShipDateDays = 5).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(preorderItem, regularItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.first().cartItemTokens).containsExactly(regularItem.token)
        assertThat(shipmentGroups.last().cartItemTokens).containsExactly(preorderItem.token)
    }

    @Test
    fun `prepack items with no ship window collapse into the consolidated group`() {
        val brandToken = Token.generate<BRAND>()
        val prepackToken = Token.generate<PREPACK>()
        val prepackItems = List(2) {
            createCartItem(expectedShipDateDays = null).copy(productCollectionToken = prepackToken.id)
        }
        val singleItem = createCartItem(expectedShipDateDays = null)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = prepackItems + singleItem)

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        val identifyingPrepackToken = prepackItems.getIdentifyingCartItem().token
        assertThat(shipmentGroups).hasSize(1)
        with(shipmentGroups.single()) {
            assertThat(cartItemTokens).containsExactlyInAnyOrder(singleItem.token, identifyingPrepackToken)
            assertThat(title).isEqualTo("Ships ASAP")
        }
    }

    @Test
    fun `open sizing items with a ship window are excluded from consolidation`() {
        val brandToken = Token.generate<BRAND>()
        val openSizingProductToken = Token.generate<PRODUCT>()
        val openSizingItems = List(2) {
            createCartItem(expectedShipDateDays = 5, expectedShipWindowDays = 2)
                .copy(productToken = openSizingProductToken.id)
        }
        val regularItem = createCartItem(expectedShipDateDays = null)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = openSizingItems + regularItem)

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            openSizingProductTokens = setOf(openSizingProductToken),
        ).getValue(brandToken)

        val identifyingOpenSizingToken = openSizingItems.getIdentifyingCartItem().token
        assertThat(shipmentGroups).hasSize(2)
        assertThat(shipmentGroups.single { it.title == "Ships ASAP" }.cartItemTokens).containsExactly(regularItem.token)
        with(shipmentGroups.single { it.cartItemTokens.single() == identifyingOpenSizingToken }) {
            assertThat(title).isEqualTo("Ships in 5-7 days")
            assertThat(expectedShipDate?.toDateTime()).isEqualTo(clock.currentDateTime().plusDays(5))
            assertThat(expectedShipWindowDays).isEqualTo(2L)
        }
    }

    @Test
    fun `open sizing items with distinct derived style keys are not collapsed into one style group`() {
        val brandToken = Token.generate<BRAND>()
        val openSizingProductToken = Token.generate<PRODUCT>()
        val openSizingItems = List(2) {
            createCartItem(expectedShipDateDays = 5, expectedShipWindowDays = 2)
                .copy(productToken = openSizingProductToken.id)
        }
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = openSizingItems)

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            openSizingProductTokens = setOf(openSizingProductToken),
            // Both options carry the fixture's shared legacy style name, so grouping on that would keep
            // only the identifying item of a single collapsed group.
            styleKeysByProductOptionToken = openSizingItems.associate { cartItem ->
                val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
                productOptionToken to "Color=$productOptionToken"
            },
        ).getValue(brandToken)

        assertThat(shipmentGroups.flatMap { it.cartItemTokens })
            .containsExactlyInAnyOrderElementsOf(openSizingItems.map { it.token })
    }

    @Test
    fun `brands with per-shipment minimums take shipments from BrandStats with the in-stock shipment first`() {
        val brandToken = Token.generate<BRAND>()
        val asapItem = createCartItem(expectedShipDateDays = null)
        val customLeadTimeItem = createCartItem(expectedShipDateDays = 20)
        val preorderItem = createCartItem(expectedShipDateDays = 10, expectedShipWindowDays = 5).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(preorderItem, customLeadTimeItem, asapItem))

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, brandCart.items)),
        ).getValue(brandToken)

        assertThat(shipmentGroups.map { it.cartItemTokens.toSet() to it.isPreorder }).containsExactly(
            setOf(asapItem.token!!, customLeadTimeItem.token!!) to false,
            setOf(preorderItem.token!!) to true,
        )
        assertThat(shipmentGroups.map { it.title }).containsExactly("Ships ASAP", "Ships January 11, 2016")
        assertThat(shipmentGroups.map { it.orderLabelFormatted }).containsExactly("Shipment 1 of 2", "Shipment 2 of 2")
    }

    @Test
    fun `a brand cart with one shipment in BrandStats gets no per-shipment fields`() {
        val brandToken = Token.generate<BRAND>()
        val preorderItem = createCartItem(expectedShipDateDays = 10, expectedShipWindowDays = 5).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(preorderItem))

        val shipmentGroup = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, brandCart.items)),
        ).getValue(brandToken).single()

        assertThat(shipmentGroup.cartItemTokens).containsExactly(preorderItem.token)
        assertThat(shipmentGroup.title).isEqualTo("Ships January 11, 2016")
        assertThat(shipmentGroup.identifier).isNull()
        assertThat(shipmentGroup.orderLabelFormatted).isNull()
        assertThat(shipmentGroup.shortLabelFormatted).isNull()
        assertThat(shipmentGroup.shopMoreLabel).isNull()
        assertThat(shipmentGroup.shopMoreUrl).isNull()
        assertThat(shipmentGroup.isCheckoutEligible).isNull()
    }

    @Test
    fun `a preorder shipment with different windows is dated by the combined window`() {
        val brandToken = Token.generate<BRAND>()
        val shortWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 2).copy(preordered = true)
        val longWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 10).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(shortWindowItem, longWindowItem))

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, brandCart.items)),
        ).getValue(brandToken)

        with(shipmentGroups.single()) {
            assertThat(cartItemTokens).containsExactly(shortWindowItem.token, longWindowItem.token)
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 4-21")
            assertThat(expectedShipDate).isEqualTo(longWindowItem.expectedShipDate)
        }
    }

    @Test
    fun `a preorder shipment with different windows gets the same title whatever the item order`() {
        val brandToken = Token.generate<BRAND>()
        val shortWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 2).copy(preordered = true)
        val longWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 10).copy(preordered = true)

        val titles = listOf(listOf(shortWindowItem, longWindowItem), listOf(longWindowItem, shortWindowItem)).map { items ->
            val brandCart = BrandCartFixture.create(brandToken = brandToken, items = items)
            getShipmentGroups(
                brandCarts = listOf(brandCart),
                brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, items)),
            ).getValue(brandToken).single().title
        }

        assertThat(titles).containsExactly("Ships January 4, 2016", "Ships January 4, 2016")
    }

    @Test
    fun `a started preorder alone in its opted-in brand cart is titled by today`() {
        val brandToken = Token.generate<BRAND>()
        val startedPreorderItem = createCartItem(expectedShipDateDays = -5, expectedShipWindowDays = 20).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(startedPreorderItem))

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, brandCart.items)),
        ).getValue(brandToken)

        with(shipmentGroups.single()) {
            assertThat(isPreorder).isTrue()
            assertThat(title).isEqualTo("Ships January 1, 2016")
        }
    }

    @Test
    fun `a started preorder shipment's delivery estimate starts from today`() {
        setShippingTimeEstimate(lowerBoundDays = 2, upperBoundDays = 3)
        val brandToken = Token.generate<BRAND>()
        val startedPreorderItem = createCartItem(expectedShipDateDays = -5, expectedShipWindowDays = 20).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(startedPreorderItem))

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, brandCart.items)),
        ).getValue(brandToken)

        assertThat(shipmentGroups.single().estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 3-19")
    }

    @Test
    fun `a preorder outside per-shipment minimums whose window has passed is estimated entirely from today`() {
        setShippingTimeEstimate(lowerBoundDays = 2, upperBoundDays = 3)
        val brandToken = Token.generate<BRAND>()
        val pastWindowItem = createCartItem(expectedShipDateDays = -10, expectedShipWindowDays = 5).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(pastWindowItem))

        val shipmentGroups = getShipmentGroups(listOf(brandCart)).getValue(brandToken)

        assertThat(shipmentGroups.single().estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 3-4")
    }

    @Test
    fun `a started preorder outside per-shipment minimums is titled by its window end`() {
        val brandToken = Token.generate<BRAND>()
        val startedPreorderItem = createCartItem(expectedShipDateDays = -5, expectedShipWindowDays = 20).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(startedPreorderItem))

        with(getShipmentGroups(listOf(brandCart)).getValue(brandToken).single()) {
            assertThat(isPreorder).isTrue()
            assertThat(title).isEqualTo("Ships by January 16, 2016")
        }
    }

    @Test
    fun `started preorders outside per-shipment minimums are titled by their combined window end`() {
        val brandToken = Token.generate<BRAND>()
        val shortWindowItem = createCartItem(expectedShipDateDays = -5, expectedShipWindowDays = 10)
            .copy(preordered = true, groupName = "Ships December 27, 2015")
        val longWindowItem = createCartItem(expectedShipDateDays = -5, expectedShipWindowDays = 20)
            .copy(preordered = true, groupName = "Ships December 27, 2015")
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(shortWindowItem, longWindowItem))

        with(getShipmentGroups(listOf(brandCart)).getValue(brandToken).single()) {
            assertThat(cartItemTokens).containsExactly(shortWindowItem.token, longWindowItem.token)
            assertThat(title).isEqualTo("Ships by January 16, 2016")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 1-23")
        }
    }

    @Test
    fun `future preorders outside per-shipment minimums keep the first item's window`() {
        val brandToken = Token.generate<BRAND>()
        val shortWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 10)
            .copy(preordered = true, groupName = "Ships January 4, 2016")
        val longWindowItem = createCartItem(expectedShipDateDays = 3, expectedShipWindowDays = 20)
            .copy(preordered = true, groupName = "Ships January 4, 2016")
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(shortWindowItem, longWindowItem))

        with(getShipmentGroups(listOf(brandCart)).getValue(brandToken).single()) {
            assertThat(title).isEqualTo("Ships January 4, 2016")
            assertThat(estimatedGetByDateRangeFormatted).isEqualTo("Estimated delivery Jan 4-21")
        }
    }

    @Test
    fun `a started preorder whose window was dropped keeps its group name`() {
        val brandToken = Token.generate<BRAND>()
        val startedPreorderItem = createCartItem(expectedShipDateDays = -5)
            .copy(preordered = true, expectedShipWindowDays = null, groupName = "Ships ASAP")
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(startedPreorderItem))

        assertThat(getShipmentGroups(listOf(brandCart)).getValue(brandToken).single().title).isEqualTo("Ships ASAP")
    }

    @Test
    fun `brands without shipments in BrandStats keep today's shipment groups`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            items = listOf(createCartItem(expectedShipDateDays = null), createCartItem(expectedShipDateDays = 20)),
        )

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to BrandStatsFixture.create(brandToken = brandToken)),
        )

        assertThat(shipmentGroups).isEqualTo(getShipmentGroups(listOf(brandCart)))
        assertThat(shipmentGroups.getValue(brandToken)).hasSize(2)
    }

    @Test
    fun `shipment groups fall back to today's grouping when a displayed item is missing from BrandStats`() {
        val brandToken = Token.generate<BRAND>()
        val asapItem = createCartItem(expectedShipDateDays = null)
        val preorderItem = createCartItem(expectedShipDateDays = 10).copy(preordered = true)
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(asapItem, preorderItem))

        val shipmentGroups = getShipmentGroups(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStatsWithShipments(brandToken, listOf(asapItem))),
        )

        assertThat(shipmentGroups).isEqualTo(getShipmentGroups(listOf(brandCart)))
    }

    private fun brandStatsWithShipments(brandToken: Token<BRAND>, cartItems: List<CartItem>): BrandStats {
        val itemPrice = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(50_00L, USD),
            discountedTotalItemPrice = moneyOf(50_00L, USD),
        )
        return BrandStatsFixture.create(
            brandToken = brandToken,
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = cartItems,
                itemPrices = cartItems.associate { it.token!!.toToken<CART_ITEM>() to itemPrice },
                minimumAmount = moneyOf(100_00L, USD),
                currency = USD,
            ),
        )
    }

    private fun createCartItem(expectedShipDateDays: Int?, expectedShipWindowDays: Int = 0): CartItem {
        return CartItemFixture.create(
            groupName = when {
                expectedShipDateDays == null -> "Ships ASAP"
                expectedShipWindowDays > 0 -> "Ships in $expectedShipDateDays-${expectedShipDateDays + expectedShipWindowDays} days"
                else -> "Ships in $expectedShipDateDays day${if (expectedShipDateDays > 1) "s" else ""}"
            },
            expectedShipDate = expectedShipDateDays?.let { clock.currentDateTime().plusDays(it).millis },
            expectedShipWindowDays = expectedShipWindowDays.toLong().takeUnless { expectedShipDateDays == null },
        )
    }

    private fun getShipmentGroups(
        brandCarts: List<BrandCart>,
        retailer: CartRetailer = CartRetailerFixture.create(token = retailerToken, bestLocation = retailerAddress),
        retailerShipToAddress: ResolvedRetailerShipToAddress = ResolvedRetailerShipToAddress(retailerAddress),
        cartBrands: Map<Token<BRAND>, CartBrand> = brandCarts.associate { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            brandToken to CartBrandFixture.create(token = brandToken, shipsFromAddress = brandAddress)
        },
        openSizingProductTokens: Set<Token<PRODUCT>> = setOf(),
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = brandCarts.flatMap { it.items }.associate { cartItem ->
            val productToken = cartItem.productToken!!.toToken<PRODUCT>()
            productToken to CartProductForCartRetrievalFixture.create(
                token = productToken,
                isOpenSizing = productToken in openSizingProductTokens,
            )
        },
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> = brandCarts.flatMap { it.items }.associate { cartItem ->
            val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
            productOptionToken to CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)
        },
        cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds> = mapOf(),
        isFaireSourceEligibleRetailer: Boolean = false,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?> =
            productOptions.mapValues { it.value.styleName },
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats> = mapOf(),
    ): Map<Token<BRAND>, List<ShipmentGroup>> {
        return shipmentGroupsProducer.produces(
            retailer = retailer,
            retailerShipToAddress = retailerShipToAddress,
            cartBrands = cartBrands,
            brandCarts = brandCarts,
            products = products,
            productOptions = productOptions,
            cartProductLeadTimes = cartProductLeadTimes,
            isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
            openSizingStyleKeys = OpenSizingStyleKeys(styleKeysByProductOptionToken),
            brandStatsByBrandToken = brandStatsByBrandToken,
        )
    }

    private fun setShippingTimeEstimate(lowerBoundDays: Int, upperBoundDays: Int) {
        every { shippingTimeRangeEstimator.getShippingTimeRangeEstimate(brandAddress, retailerAddress, retailerToken) } returns
            ShippingTimeEstimate(lowerBoundDays, upperBoundDays)

        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(any(), any(), any(), brandAddress, retailerAddress, retailerToken)
        } returns clock.currentDateTime().let { DateTimeRange(it.plusDays(lowerBoundDays), it.plusDays(upperBoundDays)) }
    }
}
