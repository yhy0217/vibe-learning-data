package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.BrandStatsWithShipmentsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsSchemaValidatorSuppressionsModule
import com.faire.carts.SqlDelightModule
import com.faire.carts.metrics.BackInStockFeaturedBrandCartMetric
import com.faire.carts.metrics.BackInStockFeaturedBrandCartMetric.Shipments
import com.faire.carts.nudges.CartsNudgeHelper
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.replication.ProductOptionPurchasabilityTrackingEventConsumer
import com.faire.carts.replication.RetailerEventConsumer
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartAuthChecker
import com.faire.carts.v2.CartDataFetcher
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartsCartAuthCheckerDataLoader
import com.faire.catalogs.products.createProductOptionPurchasabilityTracking
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.data.CartItem
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.retailers.createRetailer
import com.faire.retailers.insider.CartAvailableMembershipDataLoader
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.test.RunJobs
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.reflect.KClass

private const val CARTS_SERVICE_NAME = "carts"
private const val BRAND_MINIMUM_CENTS = 200_00L
private const val WHOLE_BRAND_CART_SIZE = 7

@MiskTest(startService = false)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyPurchasableCartItemShipmentTest {
    private val cartDataFetcher = mockk<CartDataFetcher>()
    private val cartsNudgeHelper = mockk<CartsNudgeHelper>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val cartItemsSizeItems = mutableListOf<List<CartItem>>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_SERVICE_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                    // The shipment label is asserted as the retailer reads it.
                    installNoopStringTranslator = false,
                ),
            )
            install(StringTranslatorModule)
            install(CartsDateFormatterModule)
            install(TestCockroachDbModule(CARTS_SERVICE_NAME))
            install(CartsSchemaValidatorSuppressionsModule)
            install(
                object : AbstractEntitiesModule() {
                    override val entities: Set<KClass<out DbEntity>> = CartsEntitiesModule.entities

                    @Provides
                    @Singleton
                    fun providesDisplayableEntityFinders():
                        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
                        return mutableSetOf()
                    }
                },
            )
            install(SqlDelightModule())
            install(TestWireAdapterModule)
            install(CoreProductsPersistenceModule)
            install(InventoryQuantityAdaptersModule)
            install(LocalizableStringReadModule)
            bind<CoreInsiderEligibilityService.DataLoader>().to<CartAvailableMembershipDataLoader>()
            bind<CartAuthChecker.DataLoader>().to<CartsCartAuthCheckerDataLoader>()
            install(BatchEventConsumerModule.create<RetailerEventConsumer>())
            install(BatchEventConsumerModule.create<ProductOptionPurchasabilityTrackingEventConsumer>())
            bind<CartDataFetcher>().toInstance(cartDataFetcher)
            bind<FaireFulfillmentEligibilityChecker>().toInstance(faireFulfillmentEligibilityChecker)
            bind<CartsNudgeHelper>().toInstance(cartsNudgeHelper)
            bind<MoneyChanger>().toInstance(FakeMoneyChanger())
        }
    }

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandStatsWithShipmentsFixture: BrandStatsWithShipmentsFixture

    @Inject
    private lateinit var recentlyPurchasableCartItemService: RecentlyPurchasableCartItemService

    private val brandToken = Token.generate<BRAND>()

    private lateinit var cartToken: Token<CART>

    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setup() {
        migratorService.startService()

        cartToken = Token.generate()
        retailerToken = serviceEventFixture.createRetailer(cartToken = cartToken).token
    }

    @Test
    @RunJobs
    fun `should describe the in-stock shipment beside a preorder shipment that reaches the brand's minimum with it`() {
        assertInStockShipmentDescribedBesidePreorderShipmentOf(preorderSubtotalCents = 100_00L)
    }

    @Test
    @RunJobs
    fun `should describe the in-stock shipment beside a preorder shipment above the minimum on its own`() {
        assertInStockShipmentDescribedBesidePreorderShipmentOf(preorderSubtotalCents = 250_00L)
    }

    @Test
    @RunJobs
    fun `should describe the in-stock shipment beside a preorder shipment that leaves the brand cart below its minimum`() {
        assertInStockShipmentDescribedBesidePreorderShipmentOf(preorderSubtotalCents = 50_00L)
    }

    @Test
    @RunJobs
    fun `should describe a preordered restocked item's own shipment and link to its ship date`() {
        val shipDateMillis = daysFromNowMillis(30)
        val restockedItem = seedRestockedItem().asPreorder(shipDateMillis)
        stubBrandCart(mapOf(restockedItem to 90_00L, inStockItem() to 150_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(shipmentLabel).isEqualTo("Shipment 2 of 2")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(90_00L)
            assertThat(brandMinimum!!.amountCents).isEqualTo(BRAND_MINIMUM_CENTS)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(110_00L)
            assertThat(brandCartSize).isEqualTo(1)
        }
        assertBrandPageFilteredTo(response, filters = shipDateFilter(shipDateMillis))
    }

    @Test
    @RunJobs
    fun `should filter the link to and count only the items of the restocked item's shipment`() {
        val shipDateMillis = daysFromNowMillis(30)
        val restockedItem = seedRestockedItem().asPreorder(shipDateMillis)
        val sameShipmentItem = inStockItem().asPreorder(shipDateMillis)
        stubBrandCart(
            mapOf(
                restockedItem to 40_00L,
                sameShipmentItem to 30_00L,
                inStockItem().asPreorder(daysFromNowMillis(60)) to 80_00L,
                inStockItem() to 60_00L,
            ),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(shipmentLabel).isEqualTo("Shipment 2 of 3")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(70_00L)
            assertThat(brandCartSize).isEqualTo(2)
        }
        assertThat(cartItemsSizeItems.single()).containsExactlyInAnyOrder(restockedItem, sameShipmentItem)
        assertBrandPageFilteredTo(response, filters = shipDateFilter(shipDateMillis))
    }

    @Test
    @RunJobs
    fun `should send the label and numbers without a link for a preorder shipment with no ship date`() {
        val restockedItem = seedRestockedItem().asPreorder(shipDateMillis = null)
        stubBrandCart(mapOf(restockedItem to 90_00L, inStockItem() to 150_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(shipmentLabel).isEqualTo("Shipment 2 of 2")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(90_00L)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(110_00L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(shipmentShopMoreUrl).isNull()
        }
    }

    @Test
    @RunJobs
    fun `should send no amount below the minimum when the restocked item's shipment reaches it alone`() {
        val restockedItem = seedRestockedItem()
        stubBrandCart(mapOf(restockedItem to 230_00L, inStockItem().asPreorder(daysFromNowMillis(30)) to 50_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(shipmentLabel).isEqualTo("Shipment 1 of 2")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(230_00L)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(0L)
        }
    }

    @Test
    @RunJobs
    fun `should describe the newest restock's shipment when restocked items sit in different shipments`() {
        val shipDateMillis = daysFromNowMillis(30)
        val olderRestockedItem = seedRestockedItem(restockedHoursAgo = 3)
        val newestRestockedItem = seedRestockedItem(restockedHoursAgo = 1).asPreorder(shipDateMillis)
        stubBrandCart(mapOf(olderRestockedItem to 150_00L, newestRestockedItem to 90_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(newestRestockedItem.token)
            assertThat(shipmentLabel).isEqualTo("Shipment 2 of 2")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(90_00L)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(110_00L)
        }
        assertBrandPageFilteredTo(response, filters = shipDateFilter(shipDateMillis))
    }

    @Test
    @RunJobs
    fun `should describe the whole brand cart when none of its shipments holds the restocked item`() {
        val restockedItem = seedRestockedItem()
        stubBrandCart(
            subtotalCentsByCartItem = mapOf(
                restockedItem to 70_00L,
                inStockItem() to 50_00L,
                inStockItem().asPreorder(daysFromNowMillis(30)) to 100_00L,
            ),
            itemsOutsideShipments = setOf(restockedItem),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(restockedItem.token)
            assertThat(brandCartTotal!!.amountCents).isEqualTo(150_00L)
            assertThat(brandMinimum!!.amountCents).isEqualTo(BRAND_MINIMUM_CENTS)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(50_00L)
        }
        assertDescribesWholeBrandCart(response)
        assertFeaturedBrandCartRecorded(Shipments.SEVERAL, describesShipment = false)
    }

    @Test
    @RunJobs
    fun `should describe the whole brand cart when its items form one shipment`() {
        stubBrandCart(mapOf(seedRestockedItem() to 70_00L, inStockItem() to 50_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(brandCartTotal!!.amountCents).isEqualTo(120_00L)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(80_00L)
        }
        assertDescribesWholeBrandCart(response)
        assertFeaturedBrandCartRecorded(Shipments.ONE, describesShipment = false)
    }

    @Test
    @RunJobs
    fun `should describe the whole brand cart when its stats carry no shipments`() {
        stubBrandCart(mapOf(seedRestockedItem() to 70_00L, inStockItem() to 50_00L), splitIntoShipments = false)

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.brandCartTotal!!.amountCents).isEqualTo(120_00L)
        assertDescribesWholeBrandCart(response)
        assertFeaturedBrandCartRecorded(Shipments.NONE, describesShipment = false)
    }

    @Test
    @RunJobs
    fun `should describe the whole brand cart for a Faire Source brand cart`() {
        stubBrandCart(
            subtotalCentsByCartItem = mapOf(seedRestockedItem() to 70_00L, inStockItem() to 50_00L),
            splitIntoShipments = false,
            launchBenefits = true,
        )
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.faireSourceLabel).isNotNull()
        assertDescribesWholeBrandCart(response)
    }

    private fun assertInStockShipmentDescribedBesidePreorderShipmentOf(preorderSubtotalCents: Long) {
        val restockedItem = seedRestockedItem()
        val otherInStockItem = inStockItem()
        stubBrandCart(
            mapOf(
                restockedItem to 70_00L,
                otherInStockItem to 50_00L,
                inStockItem().asPreorder(daysFromNowMillis(30)) to preorderSubtotalCents,
            ),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(restockedItem.token)
            assertThat(shipmentLabel).isEqualTo("Shipment 1 of 2")
            assertThat(brandCartTotal!!.amountCents).isEqualTo(120_00L)
            assertThat(brandMinimum!!.amountCents).isEqualTo(BRAND_MINIMUM_CENTS)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(80_00L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(cartItemTotalAmount!!.amountCents).isEqualTo(70_00L)
        }
        assertThat(cartItemsSizeItems.single()).containsExactly(restockedItem, otherInStockItem)
        assertBrandPageFilteredTo(response, filters = "ship_date:now")
        assertFeaturedBrandCartRecorded(Shipments.SEVERAL, describesShipment = true)
    }

    private fun assertDescribesWholeBrandCart(response: GetRecentlyPurchasableCartItemResponse) {
        with(response) {
            assertThat(brandCartSize).isEqualTo(WHOLE_BRAND_CART_SIZE)
            assertThat(shipmentLabel).isNull()
            assertThat(shipmentShopMoreUrl).isNull()
        }
        assertThat(cartItemsSizeItems).isEmpty()
    }

    private fun assertBrandPageFilteredTo(response: GetRecentlyPurchasableCartItemResponse, filters: String) {
        assertThat(response.shipmentShopMoreUrl).startsWith("/brand/")
        with("https://www.faire.com".toHttpUrl().resolve(response.shipmentShopMoreUrl!!)!!) {
            assertThat(encodedPath).isEqualTo("/brand/${brandToken.id}")
            assertThat(queryParameterNames).containsExactly("filters")
            assertThat(queryParameter("filters")).isEqualTo(filters)
        }
    }

    private fun assertFeaturedBrandCartRecorded(shipments: Shipments, describesShipment: Boolean) {
        MetricAssert.assertThatMetric(BackInStockFeaturedBrandCartMetric)
            .withAnyLabels()
            .withLabels(
                BackInStockFeaturedBrandCartMetric.Labels.SHIPMENTS withValue shipments,
                BackInStockFeaturedBrandCartMetric.Labels.DESCRIBES_SHIPMENT withValue describesShipment,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun seedRestockedItem(restockedHoursAgo: Int = 1): CartItem {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val now = clock.currentDateTime()
        val cartItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            addedToCartAt = now.minusDays(1),
            brandToken = brandToken,
        )
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = now.minusHours(restockedHoursAgo + 2),
            lastBecamePurchasableAt = now.minusHours(restockedHoursAgo),
        )
        return CartItemFixture.create(
            token = cartItemToken,
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
        )
    }

    private fun inStockItem(): CartItem = CartItemFixture.create(brandToken = brandToken, quantity = 1L)

    private fun daysFromNowMillis(days: Int): Long = clock.currentDateTime().plusDays(days).millis

    /**
     * Loads [subtotalCentsByCartItem]'s items, all available, as the only brand cart, with stats split into
     * shipments the way carts splits a brand cart with separate order minimums unless [splitIntoShipments] is false.
     * The shipments leave out [itemsOutsideShipments], as when an item's quantity changed after the candidate query.
     */
    private fun stubBrandCart(
        subtotalCentsByCartItem: Map<CartItem, Long>,
        splitIntoShipments: Boolean = true,
        itemsOutsideShipments: Set<CartItem> = setOf(),
        launchBenefits: Boolean = false,
    ) {
        val items = subtotalCentsByCartItem.keys.toList()
        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            fulfilledByFaireBenefitsType = if (launchBenefits) FULFILLED_BY_FAIRE_LAUNCH_BENEFITS else null,
            items = items,
        )
        every { cartDataFetcher.getCartData(any(), any(), any()) } returns CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = items,
            brandCarts = listOf(brandCart),
            brands = mapOf(brandToken to CartBrandFixture.create(token = brandToken)),
            products = items.associate {
                it.productToken!!.toToken<PRODUCT>() to CartProductForCartRetrievalFixture.create(token = it.productToken!!.toToken())
            },
            productOptions = items.associate { item ->
                val productOptionToken = item.productOptionToken!!.toToken<PRODUCT_OPTION>()
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)
            },
        )
        val brandStats = if (splitIntoShipments) {
            brandStatsWithShipmentsFixture.create(
                subtotalCentsByCartItem = subtotalCentsByCartItem - itemsOutsideShipments,
                minimumCents = BRAND_MINIMUM_CENTS,
            )
        } else {
            unsplitBrandStats(totalCents = subtotalCentsByCartItem.values.sum())
        }
        every { cartsNudgeHelper.getBrandStatsByBrandToken(any(), any(), any()) } returns mapOf(
            brandToken to BrandStatsWithItemBreakdown(
                brandStats = brandStats,
                itemsToTotal = subtotalCentsByCartItem.entries.associate {
                    it.key.token!!.toToken<CART_ITEM>() to moneyOf(it.value, USD)
                },
            ),
        )
        every { cartsNudgeHelper.getBrandCartSize(any(), any()) } returns WHOLE_BRAND_CART_SIZE
        every { cartsNudgeHelper.getCartItemsSize(any(), any(), any()) } answers {
            val shipmentItems = firstArg<List<CartItem>>()
            cartItemsSizeItems.add(shipmentItems)
            shipmentItems.size
        }
    }

    private fun unsplitBrandStats(totalCents: Long): BrandStats {
        return BrandStatsFixture.create(
            brandToken = brandToken,
            minimumAmount = moneyOf(BRAND_MINIMUM_CENTS, USD),
            itemTotal = moneyOf(totalCents, USD),
            amountBelowMinimum = moneyOf(BRAND_MINIMUM_CENTS - totalCents, USD),
        )
    }
}

private fun CartItem.asPreorder(shipDateMillis: Long?): CartItem = copy(preordered = true, expectedShipDate = shipDateMillis)

private fun shipDateFilter(epochMillis: Long): String {
    return "ship_date:${LocalDate.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC)}"
}
