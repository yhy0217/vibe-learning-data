package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY
import com.faire.carts.CartsSchemaValidatorSuppressionsModule
import com.faire.carts.SqlDelightModule
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandCartsByBrandTokensParams
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric.Reason
import com.faire.carts.metrics.BackInStockFeaturedBrandCartMetric
import com.faire.carts.metrics.BackInStockFeaturedBrandCartMetric.Shipments
import com.faire.carts.metrics.BackInStockItemMissingProductDataMetric
import com.faire.carts.metrics.BackInStockItemOutcomeMetric
import com.faire.carts.metrics.BackInStockItemOutcomeMetric.Outcome
import com.faire.carts.nudges.CartsNudgeHelper
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.replication.ProductOptionPurchasabilityTrackingEventConsumer
import com.faire.carts.replication.RetailerEventConsumer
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
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.retailers.createRetailer
import com.faire.retailers.insider.CartAvailableMembershipDataLoader
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import kotlin.reflect.KClass

private const val CARTS_SERVICE_NAME = "carts"
private const val BRAND_MINIMUM_CENTS = 50_00L

@MiskTest(startService = false)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyPurchasableCartItemServiceTest {
    private val cartDataFetcher = mockk<CartDataFetcher>()
    private val cartsNudgeHelper = mockk<CartsNudgeHelper>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val moneyChanger = FakeMoneyChanger()
    private val getCartDataRequests = mutableListOf<ValidatedGetCartRequest>()
    private val skipItemsMissingProductDataArgs = mutableListOf<Boolean>()
    private val brandStatsCartData = mutableListOf<CartDataWithCartProduct>()
    private val brandCartSizeCartData = mutableListOf<CartDataWithCartProduct>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_SERVICE_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                ),
            )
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
            bind<MoneyChanger>().toInstance(moneyChanger)
        }
    }

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var recentlyPurchasableCartItemService: RecentlyPurchasableCartItemService

    private lateinit var retailerToken: Token<RETAILER>

    private lateinit var cartToken: Token<CART>

    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        migratorService.startService()

        cartToken = Token.generate()
        retailerToken = serviceEventFixture.createRetailer(cartToken = cartToken).token
        productOptionToken = Token.generate()
    }

    @Test
    @RunJobs
    fun `selects the item that most recently became purchasable and maps its brand stats`() {
        val brandToken = Token.generate<BRAND>()
        val anotherProductOptionToken = Token.generate<PRODUCT_OPTION>()

        cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
            brandToken = brandToken,
        )
        val addedToCartAt = clock.currentDateTime()
        val anotherItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = anotherProductOptionToken,
            quantity = 3L,
            brandToken = brandToken,
        )

        clock.advance(Duration.ofDays(1))
        val unpurchasableAt = clock.currentDateTime().minusHours(5)
        val itemPurchasableAt = clock.currentDateTime().minusHours(2)
        val otherItemPurchasableAt = clock.currentDateTime().minusHours(1)

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = itemPurchasableAt,
        )
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = anotherProductOptionToken,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = otherItemPurchasableAt,
        )

        stubCartNudgeInfo(cartItemToken = anotherItemToken)

        val expectedCartToken = cartToken
        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartToken).isEqualTo(expectedCartToken.id)
            assertThat(productOptionToken).isEqualTo(anotherProductOptionToken.id)
            assertThat(cartItemQuantity).isEqualTo(3L)
            assertThat(brandCartTotal?.amountCents).isEqualTo(190_00L)
            assertThat(brandMinimum?.amountCents).isEqualTo(50_00L)
            assertThat(amountBelowMinimum?.amountCents).isEqualTo(0L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(cartItemTotalAmount?.amountCents).isEqualTo(90_00L)
            assertThat(cartItemToken).isEqualTo(anotherItemToken.id)
            assertThat(this.brandToken).isEqualTo(brandToken.id)
            assertThat(restockedAt).isEqualTo(otherItemPurchasableAt.millis)
            assertThat(this.addedToCartAt).isEqualTo(addedToCartAt.millis)
            assertThat(candidateBrandCartCount).isEqualTo(1)
            assertThat(candidatesTruncated).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `amountBelowMinimum is clamped at zero when the brand cart is above its minimum`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(amountBelowMinimumCentsByBrandToken = mapOf(brandToken to -140_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.amountBelowMinimum!!.amountCents).isEqualTo(0L)
    }

    @Test
    @RunJobs
    fun `amountBelowMinimum is the amount still missing when the brand cart is below its minimum`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(amountBelowMinimumCentsByBrandToken = mapOf(brandToken to 30_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.amountBelowMinimum!!.amountCents).isEqualTo(30_00L)
    }

    @Test
    @RunJobs
    fun `returns the Faire Source label for a launch-benefits brand cart of an eligible retailer`() {
        val featuredBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = featuredBrandToken, restockedHoursAgo = 2)
        seedRestockedItem(brandToken = otherBrandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(
            amountBelowMinimumCentsByBrandToken = mapOf(otherBrandToken to 20_00L),
            brandTokensWithLaunchBenefits = setOf(featuredBrandToken),
        )
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(brandToken).isEqualTo(featuredBrandToken.id)
            assertThat(faireSourceLabel).isEqualTo(FaireSourceLabelProvider.generateFaireSourceLabel())
            assertThat(faireSourceLabel!!.text).isEqualTo("Faire Source")
            assertThat(brandAvatarImage).isNull()
            assertThat(showTopShopBadge).isNull()
            assertThat(insiderFreeShipping).isNull()
        }
    }

    @Test
    @RunJobs
    fun `returns no Faire Source label for a launch-benefits brand cart when the retailer is not eligible`() {
        val launchBenefitsBrandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = launchBenefitsBrandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(brandTokensWithLaunchBenefits = setOf(launchBenefitsBrandToken))
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns false

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(brandToken).isEqualTo(launchBenefitsBrandToken.id)
            assertThat(faireSourceLabel).isNull()
        }
    }

    @Test
    @RunJobs
    fun `returns no Faire Source label for a brand cart without launch benefits`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.faireSourceLabel).isNull()
    }

    @Test
    @RunJobs
    fun `orders candidates by latest restock`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 3)
        val lastRestocked = seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 2)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(lastRestocked.id)
            assertThat(candidateBrandCartCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `same second restocks feature the lower cart item token`() {
        val brandToken = Token.generate<BRAND>()
        val cartItemTokens = List(3) { seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1) }
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(cartItemTokens.minOf { it.id })
    }

    @Test
    @RunJobs
    fun `more rows than the candidate item limit marks candidates truncated`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS, 2)
        val brandToken = Token.generate<BRAND>()
        val restockedItems = (1..3).map { seedRestockedItem(brandToken = brandToken, restockedHoursAgo = it.toLong()) }
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(restockedItems.first().id)
            assertThat(candidatesTruncated).isTrue()
            assertThat(candidateBrandCartCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `saved-for-later items take no place in the candidate item limit`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS, 1)
        seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofHours(1),
            stockOutDuration = Duration.ofHours(2),
            savedForLater = true,
        )
        val olderItemToken = seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 2)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(olderItemToken.id)
            assertThat(candidatesTruncated).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `saved-for-later items take no place in the brand cart limit`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS, 1)
        seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofHours(1),
            stockOutDuration = Duration.ofHours(2),
            savedForLater = true,
        )
        val olderItemToken = seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 2)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(olderItemToken.id)
            assertThat(candidatesTruncated).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `brand cart limit loads only the latest restocked brand carts with one cart data call`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS, 1)
        val latestBrandToken = Token.generate<BRAND>()
        val olderBrandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = olderBrandToken, restockedHoursAgo = 2)
        val latestItemToken = seedRestockedItem(brandToken = latestBrandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(amountBelowMinimumCentsByBrandToken = mapOf(olderBrandToken to -500_00L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(getCartDataRequests).hasSize(1)
        assertThat(getCartDataRequests.single().requestedBrandTokens()).containsExactly(latestBrandToken)
        with(response) {
            assertThat(cartItemToken).isEqualTo(latestItemToken.id)
            assertThat(candidateBrandCartCount).isEqualTo(2)
            assertThat(candidatesTruncated).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `three brand carts load with one cart data call and pick the furthest above its minimum`() {
        val brandTokens = List(3) { Token.generate<BRAND>() }
        val itemTokens = brandTokens.mapIndexed { index, brandToken ->
            seedRestockedItem(brandToken = brandToken, restockedHoursAgo = index + 1L)
        }
        stubCartNudgeInfo(
            amountBelowMinimumCentsByBrandToken = mapOf(
                brandTokens[0] to 20_00L,
                brandTokens[1] to -30_00L,
                brandTokens[2] to -10_00L,
            ),
            brandCartSizeByBrandToken = mapOf(brandTokens[0] to 1, brandTokens[1] to 3, brandTokens[2] to 5),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(getCartDataRequests).hasSize(1)
        assertThat(getCartDataRequests.single().requestedBrandTokens()).containsExactlyInAnyOrderElementsOf(brandTokens)
        with(response) {
            assertThat(cartItemToken).isEqualTo(itemTokens[1].id)
            assertThat(brandToken).isEqualTo(brandTokens[1].id)
            assertThat(brandCartSize).isEqualTo(3)
            assertThat(amountBelowMinimum!!.amountCents).isEqualTo(0L)
            assertThat(candidateBrandCartCount).isEqualTo(3)
            assertThat(candidatesTruncated).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `features the checkout-ready brand cart over a larger one with an unavailable item`() {
        val readyBrandToken = Token.generate<BRAND>()
        val unavailableBrandToken = Token.generate<BRAND>()
        val readyItemToken = seedRestockedItem(brandToken = readyBrandToken, restockedHoursAgo = 2)
        seedRestockedItem(brandToken = unavailableBrandToken, restockedHoursAgo = 1)
        val outOfStockItemToken =
            cartItemDbSeeder.seed(cartToken = cartToken, quantity = 1L, brandToken = unavailableBrandToken)
        stubCartNudgeInfo(
            amountBelowMinimumCentsByBrandToken = mapOf(
                readyBrandToken to -20_00L,
                unavailableBrandToken to -900_00L,
            ),
            outOfStockCartItemTokens = setOf(outOfStockItemToken),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThatMetric(BackInStockDroppedBrandCartMetric).withAnyLabels().recordedNoMetrics()
        with(response) {
            assertThat(cartItemToken).isEqualTo(readyItemToken.id)
            assertThat(brandToken).isEqualTo(readyBrandToken.id)
        }
        assertOnlyFeaturedBrandCartRecorded(checkoutReady = true)
    }

    @Test
    @RunJobs
    fun `restock age penalty comes from its setting`() {
        val oldRestockBrandToken = Token.generate<BRAND>()
        val freshRestockBrandToken = Token.generate<BRAND>()
        val oldRestockItemToken =
            seedItemRestockedDaysAgo(brandToken = oldRestockBrandToken, restockedDaysAgo = 20, addedDaysAgo = 25)
        val freshRestockItemToken =
            seedItemRestockedDaysAgo(brandToken = freshRestockBrandToken, restockedDaysAgo = 2, addedDaysAgo = 5)
        stubCartNudgeInfo(
            amountBelowMinimumCentsByBrandToken = mapOf(
                oldRestockBrandToken to -300_00L,
                freshRestockBrandToken to -150_00L,
            ),
        )

        val defaultPenaltyResponse = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY, 0L)
        val noPenaltyResponse = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(defaultPenaltyResponse.cartItemToken).isEqualTo(freshRestockItemToken.id)
        assertThat(noPenaltyResponse.cartItemToken).isEqualTo(oldRestockItemToken.id)
    }

    @Test
    @RunJobs
    fun `restock age penalty is converted from USD into the cart's currency`() {
        moneyChanger.conversionRateRetriever.configureRate(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.CAD,
            rate = 1.40,
        )
        val oldRestockBrandToken = Token.generate<BRAND>()
        val freshRestockBrandToken = Token.generate<BRAND>()
        seedItemRestockedDaysAgo(brandToken = oldRestockBrandToken, restockedDaysAgo = 12, addedDaysAgo = 15)
        val freshRestockItemToken =
            seedItemRestockedDaysAgo(brandToken = freshRestockBrandToken, restockedDaysAgo = 2, addedDaysAgo = 5)
        stubCartNudgeInfo(
            amountBelowMinimumCentsByBrandToken = mapOf(
                oldRestockBrandToken to -370_00L,
                freshRestockBrandToken to -100_00L,
            ),
            statsCurrency = CurrencyUnit.CAD,
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(freshRestockItemToken.id)
    }

    @Test
    @RunJobs
    fun `brand missing from cart data is dropped and the other brand is featured`() {
        val brandMissingFromCartData = Token.generate<BRAND>()
        val loadedBrand = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandMissingFromCartData, restockedHoursAgo = 1)
        val featuredItemToken = seedRestockedItem(brandToken = loadedBrand, restockedHoursAgo = 2)
        stubCartNudgeInfo(brandTokensMissingFromCartData = setOf(brandMissingFromCartData))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(featuredItemToken.id)
            assertThat(candidateBrandCartCount).isEqualTo(2)
        }
        assertOnlyOutcomeRecorded(Outcome.ITEM)
        assertDroppedBrandCartCount(Reason.CART_DATA_MISSING, 1)
    }

    @Test
    @RunJobs
    fun `newest candidate missing product data is skipped and the other candidate is featured`() {
        val brandToken = Token.generate<BRAND>()
        val newestItemToken = seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        val featuredItemToken = seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 2)
        stubCartNudgeInfo(cartItemTokensMissingProductData = setOf(newestItemToken))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(featuredItemToken.id)
        assertOnlyOutcomeRecorded(Outcome.ITEM)
        assertThatMetric(BackInStockItemMissingProductDataMetric).hasCountOf(1)
    }

    @Test
    @RunJobs
    fun `featured brand cart holding a line missing product data is not checkout-ready`() {
        val brandToken = Token.generate<BRAND>()
        val candidateItemToken = seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        val itemTokenMissingProductData =
            cartItemDbSeeder.seed(cartToken = cartToken, quantity = 1L, brandToken = brandToken)
        stubCartNudgeInfo(cartItemTokensMissingProductData = setOf(itemTokenMissingProductData))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(candidateItemToken.id)
        assertOnlyFeaturedBrandCartRecorded(checkoutReady = false)
        assertThatMetric(BackInStockItemMissingProductDataMetric).hasCountOf(1)
    }

    @Test
    @RunJobs
    fun `loads cart data skipping lines missing product data and records no count when none is missing`() {
        seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 1)
        stubCartNudgeInfo()

        recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(skipItemsMissingProductDataArgs).containsExactly(true)
        assertThatMetric(BackInStockItemMissingProductDataMetric).recordedNoMetrics()
    }

    @Test
    @RunJobs
    fun `stats are computed over buyable items only`() {
        val brandToken = Token.generate<BRAND>()
        val candidateItemToken = givenCandidateBesideSavedAndOutOfStockItems(brandToken)

        recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(brandStatsCartData.single()) {
            assertThat(cartItems.map { it.token }).containsExactly(candidateItemToken.id)
            assertThat(brandCarts.single().items.map { it.token }).containsExactly(candidateItemToken.id)
        }
        assertOnlyFeaturedBrandCartRecorded(checkoutReady = false)
    }

    @Test
    @RunJobs
    fun `brand cart size counts buyable items only`() {
        val brandToken = Token.generate<BRAND>()
        val candidateItemToken = givenCandidateBesideSavedAndOutOfStockItems(brandToken)

        recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(brandCartSizeCartData.single().cartItems.map { it.token }).containsExactly(candidateItemToken.id)
    }

    @Test
    @RunJobs
    fun `records NO_ACTIVE_CART when the retailer has no cart`() {
        val retailerWithoutCart = serviceEventFixture.createRetailer(cartToken = null).token

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerWithoutCart)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_ACTIVE_CART)
    }

    @Test
    @RunJobs
    fun `records NO_ITEM when no cart item qualifies`() {
        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_ITEM)
    }

    @Test
    @RunJobs
    fun `records NO_ITEM without a cart data load when the brand cart limit is below 1`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS, -1)
        seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 1)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertThat(getCartDataRequests).isEmpty()
        assertOnlyOutcomeRecorded(Outcome.NO_ITEM)
    }

    @Test
    @RunJobs
    fun `records NO_BRAND_CART_LEFT when no candidate brand cart loaded`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(brandTokensMissingFromCartData = setOf(brandToken))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_BRAND_CART_LEFT)
        assertDroppedBrandCartCount(Reason.CART_DATA_MISSING, 1).recordedNoOtherMetrics()
    }

    @Test
    @RunJobs
    fun `records one dropped count per reason`() {
        val savedForLaterBrandToken = Token.generate<BRAND>()
        val onVacationBrandToken = Token.generate<BRAND>()
        val outOfStockBrandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = savedForLaterBrandToken, restockedHoursAgo = 1)
        seedRestockedItem(brandToken = onVacationBrandToken, restockedHoursAgo = 1)
        val outOfStockItemToken = seedRestockedItem(brandToken = outOfStockBrandToken, restockedHoursAgo = 1)
        val featuredItemToken = seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 2)
        stubCartNudgeInfo(
            brandTokensSavedForLater = setOf(savedForLaterBrandToken),
            brandTokensOnVacation = setOf(onVacationBrandToken),
            outOfStockCartItemTokens = setOf(outOfStockItemToken),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(featuredItemToken.id)
        assertOnlyOutcomeRecorded(Outcome.ITEM)
        assertDroppedBrandCartCount(Reason.SAVED_FOR_LATER, 1)
        assertDroppedBrandCartCount(Reason.ON_VACATION, 1)
        assertDroppedBrandCartCount(Reason.NO_AVAILABLE_CANDIDATE, 1)
    }

    @Test
    @RunJobs
    fun `only brand cart above its maximum leaves no alert`() {
        val brandToken = Token.generate<BRAND>()
        seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        stubCartNudgeInfo(amountOverMaximumCentsByBrandToken = mapOf(brandToken to 1L))

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_BRAND_CART_LEFT)
        assertDroppedBrandCartCount(Reason.ABOVE_MAXIMUM, 1).recordedNoOtherMetrics()
    }

    @Test
    @RunJobs
    fun `records ITEM when an item is featured`() {
        seedRestockedItem(brandToken = Token.generate(), restockedHoursAgo = 1)
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartToken).isNotNull()
        assertOnlyOutcomeRecorded(Outcome.ITEM)
    }

    @Test
    @RunJobs
    fun `excludes items that became purchasable before being added to cart`() {
        val itemAddedTime = clock.currentDateTime()
        cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            addedToCartAt = itemAddedTime,
        )

        val purchasableDateBeforeAdd = itemAddedTime.minusHours(2)

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = itemAddedTime.minusHours(3),
            lastBecamePurchasableAt = purchasableDateBeforeAdd,
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes items removed from cart ie having zero quantity`() {
        val cartItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
            addedToCartAt = clock.currentDateTime(),
        )

        val itemAddedTime = clock.currentDateTime()
        clock.advance(Duration.ofDays(1))
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = itemAddedTime.plusHours(1),
            lastBecamePurchasableAt = clock.currentDateTime().minusHours(4),
        )

        stubCartNudgeInfo(cartItemToken = cartItemToken)

        val responseBeforeRemovingMostRecentItem =
            recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertThat(responseBeforeRemovingMostRecentItem.cartToken).isNotNull()

        removeFromCart(cartItemToken)

        val responseAfterRemovingMostRecentItem =
            recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(responseAfterRemovingMostRecentItem)
    }

    @Test
    @RunJobs
    fun `returns empty when retailer has no cart items`() {
        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes items without purchasability tracking`() {
        cartItemDbSeeder.seed(cartToken = cartToken, productOptionToken = productOptionToken, quantity = 1L)

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes items that became unpurchasable after becoming purchasable`() {
        cartItemDbSeeder.seed(cartToken = cartToken, productOptionToken = productOptionToken, quantity = 1L)

        clock.advance(Duration.ofHours(1))
        val purchasableDate = clock.currentDateTime()
        clock.advance(Duration.ofHours(1))
        val unpurchasableDate = clock.currentDateTime()

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = unpurchasableDate,
            lastBecamePurchasableAt = purchasableDate,
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes items that are currently unpurchasable with no purchasable history`() {
        cartItemDbSeeder.seed(cartToken = cartToken, productOptionToken = productOptionToken, quantity = 1L)

        val unpurchasableDate = clock.currentDateTime()

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = unpurchasableDate,
            lastBecamePurchasableAt = null,
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes a restock that followed a stock-out shorter than the minimum`() {
        seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofMinutes(61),
            stockOutDuration = Duration.ofMinutes(59),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_ITEM)
    }

    @Test
    @RunJobs
    fun `excludes a restock with no recorded stock-out`() {
        val now = clock.currentDateTime()
        cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            addedToCartAt = now.minusDays(1),
        )
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = null,
            lastBecamePurchasableAt = now.minusHours(1),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertEmptyNotificationData(response)
        assertOnlyOutcomeRecorded(Outcome.NO_ITEM)
    }

    @Test
    @RunJobs
    fun `includes a restock that followed a stock-out of exactly the minimum`() {
        val itemToken = seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofMinutes(60),
            stockOutDuration = Duration.ofMinutes(60),
        )
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(itemToken.id)
    }

    @Test
    @RunJobs
    fun `features the other item when the newer restock followed a short stock-out`() {
        seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofHours(1),
            stockOutDuration = Duration.ofMinutes(30),
        )
        val itemAfterLongStockOut = seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofHours(2),
            stockOutDuration = Duration.ofHours(3),
        )
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        with(response) {
            assertThat(cartItemToken).isEqualTo(itemAfterLongStockOut.id)
            assertThat(candidateBrandCartCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `minimum stock-out comes from its setting`() {
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES, 10)
        val itemToken = seedItemRestockedAfterStockOut(
            brandToken = Token.generate(),
            restockedAgo = Duration.ofHours(1),
            stockOutDuration = Duration.ofMinutes(30),
        )
        stubCartNudgeInfo()

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)

        assertThat(response.cartItemToken).isEqualTo(itemToken.id)
    }

    @Test
    @RunJobs
    fun `excludes items beyond purchasable cutoff`() {
        val cutOffDays = 10
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF, cutOffDays)

        cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
            addedToCartAt = clock.currentDateTime(),
        )

        clock.advance(Duration.ofDays(1))
        val unpurchasableAt = clock.currentDateTime()

        clock.advance(Duration.ofDays(1))
        val purchasableAt = clock.currentDateTime()

        clock.advance(Duration.ofDays(cutOffDays.toLong()))

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = purchasableAt,
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(response)
    }

    @Test
    @RunJobs
    fun `excludes items beyond added-to-cart cutoff`() {
        val cutOffDays = 10
        settingsMutator.writeSingleValue(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF, cutOffDays)

        cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
            addedToCartAt = clock.currentDateTime(),
        )

        clock.advance(Duration.ofDays(cutOffDays.toLong()))

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = clock.currentDateTime().minusHours(2),
            lastBecamePurchasableAt = clock.currentDateTime().minusHours(1),
        )

        val response = recentlyPurchasableCartItemService.findRecentlyPurchasableCartItem(retailerToken)
        assertEmptyNotificationData(response)
    }

    private fun removeFromCart(cartItemToken: Token<CART_ITEM>) {
        transactor.callPrimary { session ->
            CartItemQueries.findByToken(session, cartItemToken).setQuantityForTesting(0)
        }
    }

    private fun seedRestockedItem(brandToken: Token<BRAND>, restockedHoursAgo: Long): Token<CART_ITEM> {
        return seedItemRestockedAfterStockOut(
            brandToken = brandToken,
            restockedAgo = Duration.ofHours(restockedHoursAgo),
            stockOutDuration = Duration.ofHours(2),
        )
    }

    private fun seedItemRestockedDaysAgo(
        brandToken: Token<BRAND>,
        restockedDaysAgo: Long,
        addedDaysAgo: Long,
    ): Token<CART_ITEM> {
        return seedItemRestockedAfterStockOut(
            brandToken = brandToken,
            restockedAgo = Duration.ofDays(restockedDaysAgo),
            stockOutDuration = Duration.ofDays(1),
            addedAgo = Duration.ofDays(addedDaysAgo),
        )
    }

    private fun seedItemRestockedAfterStockOut(
        brandToken: Token<BRAND>,
        restockedAgo: Duration,
        stockOutDuration: Duration,
        addedAgo: Duration = Duration.ofDays(1),
        savedForLater: Boolean = false,
    ): Token<CART_ITEM> {
        val itemProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val now = clock.currentDateTime()
        val cartItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productOptionToken = itemProductOptionToken,
            quantity = 1L,
            addedToCartAt = now.minus(addedAgo.toMillis()),
            brandToken = brandToken,
            savedForLater = savedForLater,
        )
        val restockedAt = now.minus(restockedAgo.toMillis())
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = itemProductOptionToken,
            lastBecameUnpurchasableAt = restockedAt.minus(stockOutDuration.toMillis()),
            lastBecamePurchasableAt = restockedAt,
        )
        return cartItemToken
    }

    private fun givenCandidateBesideSavedAndOutOfStockItems(brandToken: Token<BRAND>): Token<CART_ITEM> {
        val candidateItemToken = seedRestockedItem(brandToken = brandToken, restockedHoursAgo = 1)
        cartItemDbSeeder.seed(cartToken = cartToken, quantity = 1L, brandToken = brandToken, savedForLater = true)
        val outOfStockItemToken = cartItemDbSeeder.seed(cartToken = cartToken, quantity = 1L, brandToken = brandToken)
        stubCartNudgeInfo(outOfStockCartItemTokens = setOf(outOfStockItemToken))
        return candidateItemToken
    }

    private fun stubCartNudgeInfo(
        cartItemToken: Token<CART_ITEM>? = null,
        amountBelowMinimumCentsByBrandToken: Map<Token<BRAND>, Long> = mapOf(),
        amountOverMaximumCentsByBrandToken: Map<Token<BRAND>, Long> = mapOf(),
        brandCartSizeByBrandToken: Map<Token<BRAND>, Int> = mapOf(),
        brandTokensMissingFromCartData: Set<Token<BRAND>> = setOf(),
        brandTokensSavedForLater: Set<Token<BRAND>> = setOf(),
        brandTokensOnVacation: Set<Token<BRAND>> = setOf(),
        brandTokensWithLaunchBenefits: Set<Token<BRAND>> = setOf(),
        outOfStockCartItemTokens: Set<Token<CART_ITEM>> = setOf(),
        cartItemTokensMissingProductData: Set<Token<CART_ITEM>> = setOf(),
        statsCurrency: CurrencyUnit = CurrencyUnit.USD,
    ) {
        every { cartDataFetcher.getCartData(any(), any(), any()) } answers {
            val request = secondArg<ValidatedGetCartRequest>()
            getCartDataRequests.add(request)
            skipItemsMissingProductDataArgs.add(thirdArg())
            val loadedBrandTokens = request.requestedBrandTokens() - brandTokensMissingFromCartData
            transactor.callPrimaryReadOnly { session ->
                val requestedDbCartItems = CartItemQueries.getCartItems(session, request.cartToken, request.requestedBrandTokens())
                    .filter { it.brandToken in loadedBrandTokens }
                val (dbCartItemsMissingProductData, dbCartItems) = requestedDbCartItems.partition {
                    it.token in cartItemTokensMissingProductData
                }
                val toCartItem = { dbCartItem: DbCartItem ->
                    CartItemFixture.create(
                        token = dbCartItem.token,
                        brandToken = dbCartItem.brandToken,
                        productToken = dbCartItem.productToken,
                        productOptionToken = dbCartItem.productOptionToken,
                        productCollectionToken = dbCartItem.productCollectionToken,
                        quantity = dbCartItem.quantity,
                    ).copy(savedForLater = dbCartItem.savedForLater)
                }
                val cartItemsByBrandToken = dbCartItems.groupBy(
                    keySelector = { it.brandToken },
                    valueTransform = toCartItem,
                )
                val brandCarts = loadedBrandTokens.map { brandToken ->
                    val state = if (brandToken in brandTokensSavedForLater) {
                        BrandCart.State.SAVED_FOR_LATER
                    } else {
                        BrandCart.State.ACTIVE
                    }
                    val benefitsType = if (brandToken in brandTokensWithLaunchBenefits) FULFILLED_BY_FAIRE_LAUNCH_BENEFITS else null
                    BrandCartFixture.create(
                        brandToken = brandToken,
                        state = state,
                        fulfilledByFaireBenefitsType = benefitsType,
                        items = cartItemsByBrandToken[brandToken].orEmpty(),
                    )
                }
                CartDataWithCartProduct(
                    requestedShipDates = mapOf(),
                    cartItems = brandCarts.flatMap { it.items },
                    brandCarts = brandCarts,
                    brands = loadedBrandTokens.associateWith { brandToken ->
                        CartBrandFixture.create(token = brandToken).copy(isOnVacation = brandToken in brandTokensOnVacation)
                    },
                    products = dbCartItems.associate { dbCartItem ->
                        dbCartItem.productToken to CartProductForCartRetrievalFixture.create(token = dbCartItem.productToken)
                    },
                    productOptions = dbCartItems.groupBy { it.productOptionToken }.mapValues { (optionToken, optionItems) ->
                        val isOutOfStock = optionItems.any { it.token in outOfStockCartItemTokens }
                        CartProductOptionForCartRetrievalFixture.create(
                            token = optionToken,
                            availableUnits = if (isOutOfStock) InventoryQuantity.Quantity.Zero else InventoryQuantity.Untracked,
                        )
                    },
                    itemsMissingProductData = dbCartItemsMissingProductData.map(toCartItem),
                )
            }
        }
        every { cartsNudgeHelper.getBrandStatsByBrandToken(any(), any(), any()) } answers {
            brandStatsCartData.add(thirdArg())
            secondArg<Set<Token<BRAND>>>().associateWith { brandToken ->
                brandStats(
                    brandToken = brandToken,
                    amountBelowMinimumCents = amountBelowMinimumCentsByBrandToken[brandToken] ?: -140_00L,
                    amountOverMaximumCents = amountOverMaximumCentsByBrandToken[brandToken] ?: -25_00L,
                    cartItemToken = cartItemToken,
                    currency = statsCurrency,
                )
            }
        }
        every { cartsNudgeHelper.getBrandCartSize(any(), any()) } answers {
            brandCartSizeCartData.add(secondArg())
            brandCartSizeByBrandToken[firstArg()] ?: 2
        }
    }

    private fun brandStats(
        brandToken: Token<BRAND>,
        amountBelowMinimumCents: Long,
        amountOverMaximumCents: Long,
        cartItemToken: Token<CART_ITEM>?,
        currency: CurrencyUnit,
    ): BrandStatsWithItemBreakdown = BrandStatsWithItemBreakdown(
        brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            minimumAmount = moneyOf(BRAND_MINIMUM_CENTS, currency),
            maximumAmount = moneyOf(BRAND_MINIMUM_CENTS - amountBelowMinimumCents - amountOverMaximumCents, currency),
            availableToShipTotal = moneyOf(BRAND_MINIMUM_CENTS - amountBelowMinimumCents, currency),
            itemTotal = moneyOf(BRAND_MINIMUM_CENTS - amountBelowMinimumCents, currency),
            originalItemTotal = moneyOf(BRAND_MINIMUM_CENTS - amountBelowMinimumCents, currency),
            amountBelowMinimum = moneyOf(amountBelowMinimumCents, currency),
            amountOverMaximum = moneyOf(amountOverMaximumCents, currency),
        ),
        itemsToTotal = cartItemToken?.let { mapOf(it to moneyOf(90_00L, currency)) } ?: mapOf(),
    )

    private fun assertDroppedBrandCartCount(
        reason: Reason,
        expectedCount: Int,
    ): MetricAssert.CounterAssert<BackInStockDroppedBrandCartMetric, Long> =
        assertThatMetric(BackInStockDroppedBrandCartMetric)
            .withLabels(BackInStockDroppedBrandCartMetric.Labels.REASON withValue reason)
            .hasCountOf(expectedCount)

    private fun assertOnlyOutcomeRecorded(outcome: Outcome) {
        assertThatMetric(BackInStockItemOutcomeMetric)
            .withLabels(BackInStockItemOutcomeMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun assertOnlyFeaturedBrandCartRecorded(checkoutReady: Boolean) {
        assertThatMetric(BackInStockFeaturedBrandCartMetric)
            .withLabels(
                BackInStockFeaturedBrandCartMetric.Labels.CHECKOUT_READY withValue checkoutReady,
                BackInStockFeaturedBrandCartMetric.Labels.SHIPMENTS withValue Shipments.NONE,
                BackInStockFeaturedBrandCartMetric.Labels.DESCRIBES_SHIPMENT withValue false,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun assertEmptyNotificationData(response: GetRecentlyPurchasableCartItemResponse) {
        assertThat(response.cartToken).isNull()
    }
}

private fun ValidatedGetCartRequest.requestedBrandTokens(): Set<Token<BRAND>> =
    (retrievalParams as BrandCartsByBrandTokensParams).brandTokens
