package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.inject.typeLiteral
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.Image
import com.faire.proto.data.InsiderLabel
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.tracer.TestTracerModule
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScopedProviderModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.Optional

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class GetFaireSourceCartPreviewResponseProducerTest {
    private val requestInformation = mockk<RequestInformation>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestClockModule())
            install(DefaultSettingsModule())
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(MoneyModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            install(TestAudienceProfileLookupCacheModule)
            install(TestTracerModule)
            install(TestAudienceProfileDynamoModule)
            install(NoOpMetricsModule)
            install(FaireExecutorsModule())
            install(ActionScopedDeadlineModule)
            install(object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindConstant(
                        typeLiteral<Optional<RequestInformation>>(),
                        Optional.of(requestInformation),
                    )
                }
            })
        }
    }

    @Inject
    private lateinit var producer: GetFaireSourceCartPreviewResponseProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val cartRetailer = CartRetailerFixture.create()
    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()
    private val testInsiderMessaging = FaireSourceInsiderMessaging(
        insiderInformationMessage = null,
        insiderLabel = InsiderLabel(text = "test insider label"),
    )
    private val holdbackReviewState = FaireSourceCartReviewState(
        reviewInfo = null,
        multiUserSupportEnabled = false,
    )

    @Test
    fun `returns empty response when cart token is null`() {
        val cartRetailerWithoutToken = CartRetailerFixture.create(cartToken = null)
        val brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1))
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            cartRetailer = cartRetailerWithoutToken,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            currencyUnit = CurrencyUnit.USD,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview).isNull()
    }

    @Test
    fun `returns empty response when shouldReturnFaireSourceCart is false`() {
        val brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1))
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = false,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview).isNull()
    }

    @Test
    fun `creates preview with multiple brands`() {
        val brandTotal1 = moneyOf(50_00L, "USD")
        val brandTotal2 = moneyOf(75_00L, "USD")
        val expectedTotal = moneyOf(125_00L, "USD")

        val brand1 = CartBrandFixture.create(token = brandToken1)
        val brand2 = CartBrandFixture.create(token = brandToken2)
        val brands = mapOf(brandToken1 to brand1, brandToken2 to brand2)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = brandTotal1),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = brandTotal2),
        )
        val cartItems = listOf(
            createCartItemV2(brandToken1),
            createCartItemV2(brandToken2),
            createCartItemV2(brandToken1),
        )

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(brandCount).isEqualTo(2L)
            assertThat(this.brands).hasSize(2)
            assertThat(this.brands.map { it.token }).containsExactlyInAnyOrder(brandToken1.id, brandToken2.id)
            assertThat(totalAfterDiscount).isEqualTo(expectedTotal)
            assertThat(itemCount).isEqualTo(3L)
            assertThat(insiderLabel!!.text).isEqualTo("test insider label")
            assertThat(reviewInfo).isNull()
        }
    }

    @Test
    fun `creates preview with Faire Source reviewInfo`() {
        val reviewInfo = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "Ada",
        )
        val brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1))
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = FaireSourceCartReviewState(
                reviewInfo = reviewInfo,
                multiUserSupportEnabled = true,
            ),
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview!!.reviewInfo).isEqualTo(reviewInfo)
    }

    @Test
    fun `totalAfterDiscount sums per-brand totals after all brand promos and totalBeforeDiscount sums original item totals`() {
        val brand1 = CartBrandFixture.create(token = brandToken1)
        val brand2 = CartBrandFixture.create(token = brandToken2)
        val brands = mapOf(brandToken1 to brand1, brandToken2 to brand2)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = moneyOf(40_00L, "USD"),
                originalItemTotal = moneyOf(50_00L, "USD"),
            ),
            brandToken2 to BrandStatsFixture.create(
                brandToken = brandToken2,
                itemTotal = moneyOf(60_00L, "USD"),
                originalItemTotal = moneyOf(75_00L, "USD"),
            ),
        )
        // Brand-level promos reduce each brand's total below its post-item-discount itemTotal.
        val discountedTotalsByBrand = mapOf(
            brandToken1 to BrandCartPreviewDiscountedTotals(
                itemTotal = moneyOf(40_00L, "USD"),
                originalItemTotal = moneyOf(50_00L, "USD"),
                totalAfterAllBrandPromos = moneyOf(30_00L, "USD"),
            ),
            brandToken2 to BrandCartPreviewDiscountedTotals(
                itemTotal = moneyOf(60_00L, "USD"),
                originalItemTotal = moneyOf(75_00L, "USD"),
                totalAfterAllBrandPromos = moneyOf(50_00L, "USD"),
            ),
        )
        val cartItems = listOf(
            createCartItemV2(brandToken1),
            createCartItemV2(brandToken2),
        )

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = discountedTotalsByBrand,
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(moneyOf(80_00L, "USD"))
            assertThat(totalBeforeDiscount).isEqualTo(moneyOf(125_00L, "USD"))
            // `total` is the pre-brand-promo subtotal from the same pricing basis as totalAfterDiscount.
            assertThat(total).isEqualTo(moneyOf(100_00L, "USD"))
        }
    }

    @Test
    fun `total and totalAfterDiscount use the same discounted-totals pricing basis`() {
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = moneyOf(250_00L, "USD"),
                originalItemTotal = moneyOf(250_00L, "USD"),
            ),
        )
        val discountedTotalsByBrand = mapOf(
            brandToken1 to BrandCartPreviewDiscountedTotals(
                itemTotal = moneyOf(150_00L, "USD"),
                originalItemTotal = moneyOf(150_00L, "USD"),
                totalAfterAllBrandPromos = moneyOf(150_00L, "USD"),
            ),
        )

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = discountedTotalsByBrand,
            cartItemsV2 = listOf(createCartItemV2(brandToken1)),
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(total).isEqualTo(moneyOf(150_00L, "USD"))
            assertThat(totalAfterDiscount).isEqualTo(moneyOf(150_00L, "USD"))
            assertThat(totalBeforeDiscount).isNull()
        }
    }

    @Test
    fun `does not show totalBeforeDiscount when same as totalAfterDiscount`() {
        val brandTotal = moneyOf(80_00L, "USD")
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = brandTotal,
                originalItemTotal = brandTotal,
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(brandTotal)
            assertThat(totalBeforeDiscount).isNull()
        }
    }

    @Test
    fun `totalAfterDiscount falls back to itemTotal for brands without discounted totals`() {
        val brand1 = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand1)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = moneyOf(40_00L, "USD"),
                originalItemTotal = moneyOf(50_00L, "USD"),
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(moneyOf(40_00L, "USD"))
            assertThat(totalBeforeDiscount).isEqualTo(moneyOf(50_00L, "USD"))
            assertThat(total).isEqualTo(totalAfterDiscount)
        }
    }

    @Test
    fun `limits cart item images to 5 in round-robin fashion`() {
        val brandToken3 = Token.generate<BRAND>()
        val brand1 = CartBrandFixture.create(token = brandToken1)
        val brand2 = CartBrandFixture.create(token = brandToken2)
        val brand3 = CartBrandFixture.create(token = brandToken3)
        val brands = mapOf(brandToken1 to brand1, brandToken2 to brand2, brandToken3 to brand3)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            brandToken3 to BrandStatsFixture.create(brandToken = brandToken3),
        )

        val cartItems = listOf(
            createCartItemV2(brandToken1, createTestImage("https://example.com/brand1-item1.jpg")),
            createCartItemV2(brandToken1, createTestImage("https://example.com/brand1-item2.jpg")),
            createCartItemV2(brandToken1, createTestImage("https://example.com/brand1-item3.jpg")),
            createCartItemV2(brandToken2, createTestImage("https://example.com/brand2-item1.jpg")),
            createCartItemV2(brandToken3, createTestImage("https://example.com/brand3-item1.jpg")),
            createCartItemV2(brandToken3, createTestImage("https://example.com/brand3-item2.jpg")),
        )

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(itemCount).isEqualTo(6L)
            assertThat(cartItemImages).hasSize(5)
            // grabs one from each brand until it has 5.
            // If one brand runs out of items (in this case brand2), it skips to the next brand.
            assertThat(cartItemImages.map { it.url }).containsExactly(
                "https://example.com/brand1-item1.jpg",
                "https://example.com/brand2-item1.jpg",
                "https://example.com/brand3-item1.jpg",
                "https://example.com/brand1-item2.jpg",
                "https://example.com/brand3-item2.jpg",
            )
        }
    }

    @Test
    fun `producer handles cart items without images`() {
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1))
        val cartItems = listOf(
            createCartItemV2(brandToken1, null), // no image
            createCartItemV2(brandToken1, createTestImage("https://example.com/item1.jpg")),
            createCartItemV2(brandToken1, null), // no image
        )

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(itemCount).isEqualTo(3L)
            assertThat(cartItemImages).hasSize(1)
            assertThat(cartItemImages.first().url).isEqualTo("https://example.com/item1.jpg")
        }
    }

    @Test
    fun `producer calculates amount below minimum correctly`() {
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(150_00L, "USD"))

        val brandTotal = moneyOf(100_00L, "USD") // Below minimum
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = brandTotal))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            currencyUnit = CurrencyUnit.USD,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(brandTotal)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(150_00L, "USD"))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(50_00L, "USD"))
        }
    }

    @Test
    fun `producer sets amount below minimum to zero when total exceeds minimum`() {
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        val brandTotal = moneyOf(150_00L, "USD") // Above minimum
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = brandTotal))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(brandTotal)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(100_00L, "USD"))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(0L, "USD"))
        }
    }

    @Test
    fun `producer sets amount below minimum to zero in a Double Dash window`() {
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(150_00L, "USD"))

        val brandTotal = moneyOf(100_00L, "USD") // Below minimum
        val brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1))
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = brandTotal))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = true,
        )

        with(result.preview!!) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(150_00L, "USD"))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(0L, "USD"))
        }
    }

    @Test
    fun `returns preview when minimum reached filter applied and total is below minimum in a Double Dash window`() {
        val brandTotal = moneyOf(25_00L, "USD") // Below FBF minimum
        val brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1))
        val brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = brandTotal))
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = true,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = true,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(brandTotal)
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(0L, "USD"))
        }
    }

    @Test
    fun `returns preview when minimum reached filter applied and brand meets FBF threshold`() {
        val brandTotal = moneyOf(100_00L, "USD") // $50 above FBF minimum
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = brandTotal,
                amountBelowMinimum = moneyOf(-50_00L, "USD"), // brand cart has same min as FBF threshold
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = true,
            faireSourceBrandCartsMatchQuery = true, // Query/filters match + FBF threshold should allow preview
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(brandTotal)
            assertThat(brandCount).isEqualTo(1L)
        }
    }

    @Test
    fun `returns preview when minimum reached filter applied and total meets FBF threshold`() {
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = moneyOf(35_00L, "USD"), // $15 below FBF/brand min
                amountBelowMinimum = moneyOf(15_00L, "USD"),
            ),
            brandToken2 to BrandStatsFixture.create(
                brandToken = brandToken2,
                itemTotal = moneyOf(35_00L, "USD"), // $15 below FBF/brand min ,
                amountBelowMinimum = moneyOf(15_00L, "USD"),
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = true,
            faireSourceBrandCartsMatchQuery = true, // Query/filters match + FBF threshold should allow preview
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result.preview!!) {
            assertThat(totalAfterDiscount).isEqualTo(moneyOf(70_00L, "USD"))
            assertThat(brandCount).isEqualTo(1L)
        }
    }

    @Test
    fun `returns empty response when minimum reached filter applied but no minimums reached`() {
        val brandTotal = moneyOf(25_00L, "USD") // $25 below FBF minimum
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = brandTotal,
                amountBelowMinimum = moneyOf(25_00L, "USD"), // Brand cart has same min as FBF threshold
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = true,
            faireSourceBrandCartsMatchQuery = true,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview).isNull()
    }

    @Test
    fun `returns empty response when no minimum reached filter and query does not match`() {
        val brandTotal = moneyOf(100_00L, "USD") // $50 above minimum, but no filter applied
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = brandTotal,
                amountBelowMinimum = moneyOf(-50_00L, "USD"), // Brand cart has same min as FBF threshold
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = false,
            faireSourceBrandCartsMatchQuery = false,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview).isNull()
    }

    @Test
    fun `returns empty response when minimum reached filter met but query does not match`() {
        val brandTotal = moneyOf(100_00L, "USD") // $50 above minimum
        val brand = CartBrandFixture.create(token = brandToken1)
        val brands = mapOf(brandToken1 to brand)
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(
                brandToken = brandToken1,
                itemTotal = brandTotal,
                amountBelowMinimum = moneyOf(-50_00L, "USD"), // Brand cart has same min as FBF threshold
            ),
        )
        val cartItems = listOf(createCartItemV2(brandToken1))

        val result = producer.produce(
            currencyUnit = CurrencyUnit.USD,
            cartRetailer = cartRetailer,
            minimumReachedFilterApplied = true,
            faireSourceBrandCartsMatchQuery = false,
            brands = brands,
            brandStats = brandStats,
            discountedTotalsByBrand = mapOf(),
            cartItemsV2 = cartItems,
            tooltip = null,
            faireSourceInsiderMessaging = testInsiderMessaging,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result.preview).isNull()
    }

    private fun createCartItemV2(
        brandToken: Token<BRAND>,
        image: Image? = null,
    ): CartItemV2 {
        return CartItemV2(
            brandToken = brandToken.id,
            quantity = 1L,
            image = image,
        )
    }

    private fun createTestImage(url: String): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = url,
            width = 100,
            height = 100,
            type = null,
            tags = listOf(),
            sequence = null,
            altText = null,
        )
    }
}
