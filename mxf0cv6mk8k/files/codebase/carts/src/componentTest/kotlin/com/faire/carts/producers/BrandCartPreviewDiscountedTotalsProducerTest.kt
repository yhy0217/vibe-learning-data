package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.TestTieredBrandPromoSelectorModule
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.proto.carts.BrandCartV2.State.READY_FOR_CHECKOUT
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandPromoCollection.Program
import com.faire.proto.data.BrandPromoCollection.Program.ABANDONED_CART_AUTOMATION
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.BrandPromoDiscountAmount
import com.faire.proto.data.FaireFundedPromo.PromoType.FIRST_ORDER_INCENTIVE
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Offer.DiscountBenefitLevel.ORDER
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartPreviewDiscountedTotalsProducerTest {
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestTieredBrandPromoSelectorModule)
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(TestMoneyChangerModule)
            install(TestSessionDataProviderModule())
            install(TestClockModule())
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            bind<BrandPromoDiscountMatcher>().toInstance(brandPromoDiscountMatcher)
        }
    }

    @BeforeEach
    fun setup() {
        every { brandPromoDiscountMatcher.matchForRetailer(any(), any(), any(), any(), any()) } answers { firstArg() }
    }

    @Inject
    private lateinit var producer: BrandCartPreviewDiscountedTotalsProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val brandToken = Token.generate<BRAND>()
    private val testRetailer = BrandPromoDescriptionsRetailer(
        token = Token.generate<RETAILER>(),
        country = null,
        lastOrderAt = null,
    )

    @Test
    fun `pass through discounted cart item totals for multiple brands`() {
        val brandToken2 = Token.generate<BRAND>()
        val brandStats1 = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = moneyOf(100_00L, "USD"),
            originalItemTotal = moneyOf(120_00L, "USD"),
        )
        val brandStats2 = BrandStatsFixture.create(
            brandToken = brandToken2,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = moneyOf(50_00L, "USD"),
            originalItemTotal = moneyOf(50_00L, "USD"),
        )

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(
                brandToken to brandStats1,
                brandToken2 to brandStats2,
            ),
            brandPromoCollectionsByBrandToken = mapOf(),
            faireFundedPromosByBrandToken = mapOf(),
            brandPromoDescriptionsRetailer = testRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = CurrencyUnit.USD,
        )

        assertThat(result).hasSize(2)
        with(result.getValue(brandToken)) {
            assertThat(originalItemTotal).isEqualToUSD(120_00L)
            assertThat(totalAfterAllBrandPromos).isEqualToUSD(100_00L)
        }
        with(result.getValue(brandToken2)) {
            assertThat(originalItemTotal).isEqualToUSD(50_00L)
            assertThat(totalAfterAllBrandPromos).isEqualToUSD(50_00L)
        }
    }

    @Test
    fun `ignores shop wide promo when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, false)

        val originalItemTotal = moneyOf(250_00L, "USD")
        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            originalItemTotal = originalItemTotal,
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.originalItemTotal).isEqualTo(originalItemTotal)
        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `applies shop wide promo when filter setting is disabled and promo setting is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(180_00L)
    }

    @Test
    fun `discountBps applies percentage discount to item total`() {
        val originalItemTotal = moneyOf(250_00L, "USD")
        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            originalItemTotal = originalItemTotal,
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.originalItemTotal).isEqualTo(originalItemTotal)
        // 10% of itemTotal (200.00) = 20.00 discount -> 200.00 - 20.00 = 180.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(180_00L)
    }

    @Test
    fun `discountAmount applies flat discount`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountAmount = moneyOf(15_00L, "USD"), minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(185_00L)
    }

    @Test
    fun `prefers retailer-currency discountAmounts over discountAmount`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "GBP"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(
                        discountAmount = moneyOf(15_00L, "USD"),
                        discountAmounts = listOf(
                            BrandPromoDiscountAmount(discountAmount = moneyOf(15_00L, "USD")),
                            BrandPromoDiscountAmount(discountAmount = moneyOf(12_00L, "GBP")),
                        ),
                        minimumAmount = moneyOf(100_00L, "USD"),
                    ),
                ),
            ),
            currencyUnit = CurrencyUnit.GBP,
        )

        assertThat(totals.originalItemTotal).isEqualToGBP(200_00L)
        assertThat(totals.totalAfterAllBrandPromos).isEqualToGBP(188_00L)
    }

    @Test
    fun `discountBps applies to availableToShipTotal for ONLY_IMMEDIATE_PRODUCTS`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // Only eligible for first tier since ONLY_IMMEDIATE_PRODUCTS only considers immediate products towards minimum spend
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                    brandPromo(discountBps = 20_00, minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
                ),
            ),
            availableToShipTotal = moneyOf(150_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // 10% of availableToShipTotal (150.00) = 15.00 discount -> 200.00 - 15.00 = 185.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(185_00L)
    }

    @Test
    fun `discountBps applies to availableToShipTotal for ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // eligible for second tier since ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED includes preorder products towards minimum spend
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                    brandPromo(discountBps = 20_00, minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
                ),
            ),
            availableToShipTotal = moneyOf(150_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // 20% of availableToShipTotal (150.00) = 30.00 discount -> 200.00 - 30.00 = 170.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(170_00L)
    }

    @Test
    fun `discountBps applies to itemTotal for ALL_PRODUCTS`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // eligible for second tier since ALL_PRODUCTS includes all products towards minimum spend
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                    brandPromo(discountBps = 20_00, minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ALL_PRODUCTS,
                ),
            ),
            availableToShipTotal = moneyOf(150_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // 20% of itemTotal (200.00) = 40.00 discount -> 200.00 - 40.00 = 160.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(160_00L)
    }

    @Test
    fun `discountAmount is capped at availableToShipTotal for ONLY_IMMEDIATE_PRODUCTS`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // Only eligible for first tier since ONLY_IMMEDIATE_PRODUCTS only considers immediate products towards minimum spend
                    brandPromo(discountAmount = moneyOf(25_00L, "USD"), minimumAmount = moneyOf(15_00L, "USD")),
                    brandPromo(discountAmount = moneyOf(50_00L, "USD"), minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
                ),
            ),
            availableToShipTotal = moneyOf(20_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // Selects first tier (availableToShipTotal=20 qualifies for min 15 but not min 175)
        // Fixed discount (25.00) capped at availableToShipTotal (20.00) -> 200.00 - 20.00 = 180.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(180_00L)
    }

    @Test
    fun `discountAmount is capped at availableToShipTotal for ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // Eligible for second tier since ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED includes preorder products towards minimum spend
                    brandPromo(discountAmount = moneyOf(25_00L, "USD"), minimumAmount = moneyOf(15_00L, "USD")),
                    brandPromo(discountAmount = moneyOf(50_00L, "USD"), minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
                ),
            ),
            availableToShipTotal = moneyOf(20_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // Selects second tier (itemTotal=200 qualifies for min 175)
        // Fixed discount (50.00) capped at availableToShipTotal (20.00) -> 200.00 - 20.00 = 180.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(180_00L)
    }

    @Test
    fun `discountAmount applies to itemTotal for ALL_PRODUCTS`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    // Eligible for second tier since ALL_PRODUCTS includes all products towards minimum spend
                    brandPromo(discountAmount = moneyOf(25_00L, "USD"), minimumAmount = moneyOf(15_00L, "USD")),
                    brandPromo(discountAmount = moneyOf(50_00L, "USD"), minimumAmount = moneyOf(175_00L, "USD")),
                    productShipAvailability = ALL_PRODUCTS,
                ),
            ),
            availableToShipTotal = moneyOf(20_00L, "USD"),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(200_00L)
        // Selects second tier (itemTotal=200 qualifies for min 175)
        // Fixed discount (50.00) not capped since discountable subtotal is itemTotal (200.00) -> 200.00 - 50.00 = 150.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(150_00L)
    }

    @Test
    fun `discount exceeding item total is clamped to zero`() {
        val totals = produce(
            itemTotal = moneyOf(10_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountAmount = moneyOf(50_00L, "USD"), minimumAmount = moneyOf(5_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.originalItemTotal).isEqualToUSD(10_00L)
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(0L)
    }

    @Test
    fun `falls back to currency conversion on discountAmount when no discountAmounts match`() {
        val itemTotal = moneyOf(200_00L, "GBP")
        val totals = produce(
            itemTotal = itemTotal,
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountAmount = moneyOf(20_00L, "USD"), minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
            currencyUnit = CurrencyUnit.GBP,
        )

        assertThat(totals.originalItemTotal).isEqualToGBP(200_00L)
        // discountAmount (20 USD) converted to GBP (14.00), then subtracted from 200 GBP
        assertThat(totals.totalAfterAllBrandPromos).isEqualToGBP(186_00L)
    }

    @Test
    fun `brand with no promo collections gets no discount`() {
        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(itemTotal = itemTotal, collections = listOf())

        assertThat(totals.originalItemTotal).isEqualTo(itemTotal)
        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `cart below promo minimum results in no discount`() {
        val itemTotal = moneyOf(50_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        assertThat(totals.originalItemTotal).isEqualTo(itemTotal)
        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `faire-funded percentage discount stacks additively with brand promo against itemTotal`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
            faireFundedPromo = FaireFundedPromo(
                percentBps = 20_00L,
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        // Both percent discounts evaluate against itemTotal independently (matches OrderCalculator):
        //   brand promo:   10% of 200.00 = 20.00
        //   faire-funded:  20% of 200.00 = 40.00
        //   total:         200.00 - 20.00 - 40.00 = 140.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(140_00L)
    }

    @Test
    fun `faire-funded percentage discount with max cap is applied correctly`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                percentBps = 20_00L,
                maxPercentageDiscountAmount = moneyOf(30_00L, "USD"),
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        // faire-funded 20% of 200.00 = 40.00, capped at 30.00 -> 200.00 - 30.00 = 170.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(170_00L)
    }

    @Test
    fun `faire-funded flat discount is applied correctly`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                amount = moneyOf(25_00L, "USD"),
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        // faire-funded flat $25 -> 200.00 - 25.00 = 175.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(175_00L)
    }

    @Test
    fun `faire-funded order-level promo is excluded from cart preview total`() {
        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                percentBps = 20_00L,
                promoType = FIRST_ORDER_INCENTIVE,
                discountLevel = ORDER,
            ),
        )

        // FOI is order-level, so it should not be subtracted from the per-brand cart preview
        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `faire-funded discount is not applied when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, false)

        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                percentBps = 20_00L,
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `faire-funded flat discount is capped at remaining subtotal`() {
        val totals = produce(
            itemTotal = moneyOf(10_00L, "USD"),
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                amount = moneyOf(50_00L, "USD"),
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        // flat discount (50.00) exceeds itemTotal (10.00), capped -> 0
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(0L)
    }

    @Test
    fun `free-shipping-only faire-funded promo contributes no discount`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val itemTotal = moneyOf(200_00L, "USD")
        val totals = produce(
            itemTotal = itemTotal,
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                freeShipping = true,
                promoType = NEW_ARRIVALS_FREE_SHIPPING,
            ),
        )

        // NEW_ARRIVALS_FREE_SHIPPING carries no percentBps or amount; total is unchanged.
        assertThat(totals.totalAfterAllBrandPromos).isEqualTo(itemTotal)
    }

    @Test
    fun `faire-funded promo with both percentBps and amount uses percent`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(),
            faireFundedPromo = FaireFundedPromo(
                percentBps = 10_00L,
                amount = moneyOf(50_00L, "USD"),
                promoType = OPENING_ORDER_DISCOUNT,
            ),
        )

        // Percent wins over flat amount: 10% of 200.00 = 20.00 -> 200.00 - 20.00 = 180.00
        // (If flat had been chosen instead, we would see 200.00 - 50.00 = 150.00.)
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(180_00L)
    }

    @Test
    fun `faire-funded discount applies per-brand without cross-contamination`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val brandTokenWithPromo = brandToken
        val brandTokenWithoutPromo = Token.generate<BRAND>()
        val itemTotalWithPromo = moneyOf(100_00L, "USD")
        val itemTotalWithoutPromo = moneyOf(80_00L, "USD")

        val brandStatsWithPromo = BrandStatsFixture.create(
            brandToken = brandTokenWithPromo,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = itemTotalWithPromo,
            originalItemTotal = itemTotalWithPromo,
        )
        val brandStatsWithoutPromo = BrandStatsFixture.create(
            brandToken = brandTokenWithoutPromo,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = itemTotalWithoutPromo,
            originalItemTotal = itemTotalWithoutPromo,
        )

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(
                brandTokenWithPromo to brandStatsWithPromo,
                brandTokenWithoutPromo to brandStatsWithoutPromo,
            ),
            brandPromoCollectionsByBrandToken = mapOf(),
            faireFundedPromosByBrandToken = mapOf(
                brandTokenWithPromo to FaireFundedPromo(
                    percentBps = 25_00L,
                    promoType = OPENING_ORDER_DISCOUNT,
                ),
            ),
            brandPromoDescriptionsRetailer = testRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = CurrencyUnit.USD,
        )

        // Eligible brand: 100.00 - 25% = 75.00
        assertThat(result.getValue(brandTokenWithPromo).totalAfterAllBrandPromos).isEqualToUSD(75_00L)
        // Other brand has no faire-funded promo: total is unchanged.
        assertThat(result.getValue(brandTokenWithoutPromo).totalAfterAllBrandPromos).isEqualTo(itemTotalWithoutPromo)
    }

    @Test
    fun `ABANDONED_CART_AUTOMATION-only collection applies the automation discount`() {
        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 15_00, minimumAmount = moneyOf(100_00L, "USD")),
                    program = ABANDONED_CART_AUTOMATION,
                ),
            ),
        )

        // 15% of 200.00 = 30.00 discount -> 170.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(170_00L)
    }

    @Test
    fun `discount BPS returned by matchForRetailer is used, not the raw promo BPS`() {
        every { brandPromoDiscountMatcher.matchForRetailer(any(), any(), any(), any(), any()) } answers {
            firstArg<BrandPromo>().copy(discountBps = 15_00L)
        }

        val totals = produce(
            itemTotal = moneyOf(200_00L, "USD"),
            collections = listOf(
                brandFundedTieredCollection(
                    brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                ),
            ),
        )

        // matchForRetailer returned 15% (brand 10% + 5% match); 15% of 200.00 = 30.00 -> 170.00
        assertThat(totals.totalAfterAllBrandPromos).isEqualToUSD(170_00L)
    }

    @Test
    fun `applies no brand promo discount when every shipment is under minimum`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val brandStats = brandStatsWithShipments(inStockCents = 100_00L, preorderCents = 80_00L)
        assertThat(brandStats.hasShipmentsAllBelowMinimum()).isTrue()

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            brandPromoCollectionsByBrandToken = mapOf(
                brandToken to listOf(
                    brandFundedTieredCollection(
                        brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                    ),
                ),
            ),
            faireFundedPromosByBrandToken = mapOf(
                brandToken to FaireFundedPromo(
                    percentBps = 10_00L,
                    promoType = OPENING_ORDER_DISCOUNT,
                ),
            ),
            brandPromoDescriptionsRetailer = testRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = USD,
        )

        with(result.getValue(brandToken)) {
            assertThat(itemTotal).isEqualToUSD(180_00L)
            assertThat(totalAfterAllBrandPromos).isEqualToUSD(180_00L)
        }
    }

    @Test
    fun `applies brand promo against above-minimum total when some shipments clear the minimum`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val brandStats = brandStatsWithShipments(inStockCents = 250_00L, preorderCents = 100_00L)
        assertThat(brandStats.shipments!!.aboveMinimumTotal).isEqualToUSD(250_00L)

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            brandPromoCollectionsByBrandToken = mapOf(
                brandToken to listOf(
                    brandFundedTieredCollection(
                        brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                    ),
                ),
            ),
            faireFundedPromosByBrandToken = mapOf(),
            brandPromoDescriptionsRetailer = testRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = USD,
        )

        with(result.getValue(brandToken)) {
            assertThat(itemTotal).isEqualToUSD(250_00L)
            // 10% of the $250 above-minimum total = $25 off -> $225
            assertThat(totalAfterAllBrandPromos).isEqualToUSD(225_00L)
        }
    }

    @Test
    fun `immediate-product promo uses above-minimum in-stock total once any shipment clears the minimum`() {
        // In-stock $150 is below the $200 minimum; preorder $250 clears it. Pricing total is the
        // above-minimum preorder amount. An ONLY_IMMEDIATE_PRODUCTS promo must use
        // aboveMinimumInStockTotal ($0), not the full availableToShipTotal ($150).
        val brandStats = brandStatsWithShipments(inStockCents = 150_00L, preorderCents = 250_00L)
        assertThat(brandStats.shipments!!.aboveMinimumTotal).isEqualToUSD(250_00L)
        assertThat(brandStats.shipments!!.aboveMinimumInStockTotal).isEqualToUSD(0L)

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            brandPromoCollectionsByBrandToken = mapOf(
                brandToken to listOf(
                    brandFundedTieredCollection(
                        brandPromo(discountBps = 10_00, minimumAmount = moneyOf(100_00L, "USD")),
                        productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
                    ),
                ),
            ),
            faireFundedPromosByBrandToken = mapOf(),
            brandPromoDescriptionsRetailer = testRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = USD,
        )

        with(result.getValue(brandToken)) {
            assertThat(itemTotal).isEqualToUSD(250_00L)
            // No immediate products remain in the pricing basis, so no promo applies.
            assertThat(totalAfterAllBrandPromos).isEqualToUSD(250_00L)
        }
    }

    private fun brandStatsWithShipments(
        inStockCents: Long,
        preorderCents: Long,
        minimumCents: Long = 200_00L,
    ): BrandStats {
        val inStockItem = CartItemFixture.create()
        val preorderItem = CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        )
        val itemPrices = mapOf(
            inStockItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                originalTotalItemPrice = moneyOf(inStockCents, USD),
                discountedTotalItemPrice = moneyOf(inStockCents, USD),
            ),
            preorderItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                originalTotalItemPrice = moneyOf(preorderCents, USD),
                discountedTotalItemPrice = moneyOf(preorderCents, USD),
            ),
        )
        val shipments = brandCartShipmentsCalculator.calculate(
            cartItems = listOf(inStockItem, preorderItem),
            itemPrices = itemPrices,
            minimumAmount = moneyOf(minimumCents, USD),
            currency = USD,
        )
        return BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = moneyOf(inStockCents + preorderCents, USD),
            originalItemTotal = moneyOf(inStockCents + preorderCents, USD),
            availableToShipTotal = moneyOf(inStockCents, USD),
            shipments = shipments,
        )
    }

    private fun produce(
        itemTotal: FaireMoney,
        collections: List<BrandPromoCollection>,
        currencyUnit: CurrencyUnit = CurrencyUnit.USD,
        originalItemTotal: FaireMoney = itemTotal,
        availableToShipTotal: FaireMoney = itemTotal,
        faireFundedPromo: FaireFundedPromo? = null,
        brandPromoDescriptionsRetailer: BrandPromoDescriptionsRetailer = testRetailer,
    ): BrandCartPreviewDiscountedTotals {
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = itemTotal,
            originalItemTotal = originalItemTotal,
            availableToShipTotal = availableToShipTotal,
        )

        val result = producer.produces(
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            brandPromoCollectionsByBrandToken = mapOf(brandToken to collections),
            faireFundedPromosByBrandToken = if (faireFundedPromo != null) mapOf(brandToken to faireFundedPromo) else mapOf(),
            brandPromoDescriptionsRetailer = brandPromoDescriptionsRetailer,
            sessionData = sessionDataProvider.setRetailerUser(),
            currencyUnit = currencyUnit,
        )

        return result.getValue(brandToken)
    }

    private fun brandFundedTieredCollection(
        vararg promos: BrandPromo,
        program: Program = BRAND_PROMOTION,
        productShipAvailability: ProductShipAvailability? = null,
    ): BrandPromoCollection = BrandPromoCollection(
        token = Token.generate<BRAND_PROMO_COLLECTION>().id,
        brandToken = brandToken.id,
        type = TIERED,
        program = program,
        productShipAvailability = productShipAvailability,
        promos = promos.toList(),
    )

    private fun brandPromo(
        discountBps: Long? = null,
        discountAmount: FaireMoney? = null,
        discountAmounts: List<BrandPromoDiscountAmount> = listOf(),
        minimumAmount: FaireMoney? = null,
    ): BrandPromo {
        return BrandPromo(
            token = Token.generate<BRAND_PROMO>().id,
            discountBps = discountBps,
            discountAmount = discountAmount,
            discountAmounts = discountAmounts,
            minimumAmount = minimumAmount,
            minimumCents = minimumAmount?.amountCents,
        )
    }
}
