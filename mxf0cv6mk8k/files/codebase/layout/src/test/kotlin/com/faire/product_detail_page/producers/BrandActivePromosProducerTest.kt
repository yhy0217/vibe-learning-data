package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.NullablePromotionalEvent.PromotionalEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.FakeMoneyChanger
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2025
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Program.ABANDONED_CART_AUTOMATION
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.FaireMoney
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandActivePromosProducerTest {
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val moneyChanger = FakeMoneyChanger()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val producer = BrandActivePromosProducer(
        brandPromoDiscountMatcher = brandPromoDiscountMatcher,
        brandPromoDescriptions = brandPromoDescriptions,
        moneyChanger = moneyChanger,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.USD
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.EUR, 0.9)
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.GBP, 0.8)
    }

    @Test
    fun `converts the promo minimum into the viewer's currency and keeps the original amount`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.EUR
        val collection = shopwideCollection(BrandPromo(token = "bp_1", minimumCents = 150_00L, minimumAmount = usd(150_00L)))
        stubMatcherAndDescriptions(collection)

        val promo = produce(catalogPromoCollections = mapOf(brandToken to listOf(collection))).single().promos.single()

        assertThat(promo.minimumAmount).isEqualTo(
            FaireMoney(
                amountCents = 135_00L,
                currency = CurrencyUnit.EUR.code,
                originalAmountCents = 150_00L,
                originalCurrency = CurrencyUnit.USD.code,
            ),
        )
        assertThat(promo.minimumCents).isEqualTo(135_00L)
    }

    @Test
    fun `leaves promo amounts unchanged for a USD viewer`() {
        val collection = shopwideCollection(
            BrandPromo(
                token = "bp_1",
                minimumCents = 150_00L,
                minimumAmount = usd(150_00L),
                discountCents = 10_00L,
                discountAmount = usd(10_00L),
            ),
        )
        stubMatcherAndDescriptions(collection)

        val promo = produce(catalogPromoCollections = mapOf(brandToken to listOf(collection))).single().promos.single()

        assertThat(promo.minimumAmount).isEqualTo(usd(150_00L))
        assertThat(promo.minimumCents).isEqualTo(150_00L)
        assertThat(promo.discountAmount).isEqualTo(usd(10_00L))
        assertThat(promo.discountCents).isEqualTo(10_00L)
    }

    @Test
    fun `converts a zero minimum into the viewer's currency`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.EUR
        val collection = shopwideCollection(BrandPromo(token = "bp_1", minimumCents = 0L, minimumAmount = usd(0L)))
        stubMatcherAndDescriptions(collection)

        val promo = produce(catalogPromoCollections = mapOf(brandToken to listOf(collection))).single().promos.single()

        assertThat(promo.minimumAmount?.amountCents).isEqualTo(0L)
        assertThat(promo.minimumAmount?.currency).isEqualTo(CurrencyUnit.EUR.code)
        assertThat(promo.minimumCents).isEqualTo(0L)
    }

    @Test
    fun `converts a fixed-amount discount into the viewer's currency`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.GBP
        val collection = shopwideCollection(
            BrandPromo(token = "bp_1", discountCents = 10_00L, discountAmount = usd(10_00L)),
        )
        stubMatcherAndDescriptions(collection)

        val promo = produce(catalogPromoCollections = mapOf(brandToken to listOf(collection))).single().promos.single()

        assertThat(promo.discountAmount).isEqualTo(
            FaireMoney(
                amountCents = 8_00L,
                currency = CurrencyUnit.GBP.code,
                originalAmountCents = 10_00L,
                originalCurrency = CurrencyUnit.USD.code,
            ),
        )
        assertThat(promo.discountCents).isEqualTo(8_00L)
    }

    @Test
    fun `abandoned cart automation only brand returns abandoned cart collection with condensed description`() {
        val abandonedCartCollection = brandPromoCollection(
            program = ABANDONED_CART_AUTOMATION,
            audience = BRAND_CRM_SEGMENT,
        )
        stubMatcherAndDescriptions(abandonedCartCollection)

        val result = produce(catalogPromoCollections = mapOf(brandToken to listOf(abandonedCartCollection)))

        assertThat(result).hasSize(1)
        assertThat(result.first().program).isEqualTo(ABANDONED_CART_AUTOMATION)
    }

    @Test
    fun `brand promotion only brand returns brand promotion collection unchanged`() {
        val brandPromotionCollection = brandPromoCollection(
            program = BRAND_PROMOTION,
            audience = ALL_RETAILERS,
        )
        stubMatcherAndDescriptions(brandPromotionCollection)

        val result = produce(catalogPromoCollections = mapOf(brandToken to listOf(brandPromotionCollection)))

        assertThat(result).hasSize(1)
        assertThat(result.first().program).isEqualTo(BRAND_PROMOTION)
    }

    @Test
    fun `mixed brand promotion and abandoned cart automation with retailer in segment returns abandoned cart`() {
        val brandPromotionCollection = brandPromoCollection(
            program = BRAND_PROMOTION,
            audience = ALL_RETAILERS,
        )
        val abandonedCartCollection = brandPromoCollection(
            program = ABANDONED_CART_AUTOMATION,
            audience = BRAND_CRM_SEGMENT,
        )
        stubMatcherAndDescriptions(abandonedCartCollection)
        stubMatcherAndDescriptions(brandPromotionCollection)

        val result = produce(
            catalogPromoCollections = mapOf(
                brandToken to listOf(brandPromotionCollection, abandonedCartCollection),
            ),
        )

        assertThat(result).hasSize(1)
        assertThat(result.first().program).isEqualTo(ABANDONED_CART_AUTOMATION)
    }

    @Test
    fun `mixed brand promotion and abandoned cart automation with retailer NOT in segment returns brand promotion`() {
        val brandPromotionCollection = brandPromoCollection(
            program = BRAND_PROMOTION,
            audience = ALL_RETAILERS,
        )
        val abandonedCartCollection = brandPromoCollection(
            program = ABANDONED_CART_AUTOMATION,
            audience = BRAND_CRM_SEGMENT,
        )
        stubMatcherAndDescriptions(brandPromotionCollection)

        // Upstream eligibility filtering removes the BRAND_CRM_SEGMENT collection before this producer runs
        // when the retailer is not in the segment, so only the BRAND_PROMOTION reaches it.
        val postUpstreamFilterCollections = listOf(brandPromotionCollection, abandonedCartCollection)
            .filterNot { it.program == ABANDONED_CART_AUTOMATION }

        val result = produce(catalogPromoCollections = mapOf(brandToken to postUpstreamFilterCollections))

        assertThat(result).hasSize(1)
        assertThat(result.first().program).isEqualTo(BRAND_PROMOTION)
    }

    @Test
    fun `builds the promo descriptions retailer from the layout retailer replica`() {
        val collection = brandPromoCollection(program = BRAND_PROMOTION, audience = ALL_RETAILERS)
        val retailerToken = Token.generate<RETAILER>()
        every { brandPromoDiscountMatcher.match(collection, any()) } returns collection
        every { brandPromoDiscountMatcher.match(any<BrandPromo>()) } answers { firstArg() }
        every {
            brandPromoDescriptions.getDescription(
                retailer = any(),
                brandPromos = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns "15% off"
        every {
            brandPromoDescriptions.getCollectionDescriptionWithLocalDiscount(
                retailer = BrandPromoDescriptions.BrandPromoDescriptionsRetailer(
                    token = retailerToken,
                    country = Country.USA,
                    lastOrderAt = 1_700_000_000_000L,
                ),
                brandPromoCollections = any(),
                faireFundedPromo = any(),
                localDiscountPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns "mapped from the replica"

        val result = produce(
            retailer = LayoutRetailer(
                token = retailerToken.id,
                countryCode = "US",
                lastOrderedAtMillis = 1_700_000_000_000L,
            ),
            catalogPromoCollections = mapOf(brandToken to listOf(collection)),
        )

        assertThat(result.first().description).isEqualTo("mapped from the replica")
    }

    @Test
    fun `applies discount matching to each promo in the active promotional event collection and converts amounts`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.EUR
        val tierOne = marketPromo(token = "bp_tier_1", discountBps = 5_00L, minimumCents = 100_00L)
        val tierTwo = marketPromo(token = "bp_tier_2", discountBps = 10_00L, minimumCents = 200_00L)
        val marketCollection = brandPromoCollection(
            program = BRAND_PROMOTION,
            audience = ALL_RETAILERS,
        ).copy(
            promotionalEventType = FAIRE_MARKET_JULY_2025,
            promos = listOf(tierOne, tierTwo),
        )
        stubPromoDescription(tierOne, "5% off")
        stubPromoDescription(tierTwo, "10% off")
        stubCollectionDescription("Up to 15% off")
        stubPromoMatch(
            promo = tierOne,
            description = "5% off",
            matched = tierOne.copy(
                discountBps = 10_00L,
                shortDescription = "10% off",
                longDescription = "10% off",
            ),
        )
        stubPromoMatch(
            promo = tierTwo,
            description = "10% off",
            matched = tierTwo.copy(
                discountBps = 15_00L,
                shortDescription = "15% off",
                longDescription = "15% off",
            ),
        )

        val promos = produce(
            promotionalEvent = promotionalEvent(isShowtimeForRetailer = true),
            promotionalEventPromoCollections = mapOf(brandToken to marketCollection),
        ).single().promos

        assertThat(promos).hasSize(2)
        with(promos[0]) {
            assertThat(discountBps).isEqualTo(10_00L)
            assertThat(shortDescription).isEqualTo("10% off")
            assertThat(longDescription).isEqualTo("10% off")
            assertThat(minimumCents).isEqualTo(90_00L)
            assertThat(minimumAmount?.currency).isEqualTo(CurrencyUnit.EUR.code)
        }
        with(promos[1]) {
            assertThat(discountBps).isEqualTo(15_00L)
            assertThat(shortDescription).isEqualTo("15% off")
            assertThat(longDescription).isEqualTo("15% off")
            assertThat(minimumCents).isEqualTo(180_00L)
            assertThat(minimumAmount?.currency).isEqualTo(CurrencyUnit.EUR.code)
        }
    }

    @Test
    fun `matches individual promos without overriding the promotional event type during pre-market`() {
        val promo = marketPromo(token = "bp_1", discountBps = 5_00L)
        val collection = shopwideCollection(promo).copy(promotionalEventType = FAIRE_MARKET_JULY_2025)
        val matchedCollectionForBanner = collection.copy(promos = listOf(promo.copy(discountBps = 10_00L)))
        every {
            brandPromoDiscountMatcher.match(collection, FAIRE_MARKET_JULY_2025)
        } returns matchedCollectionForBanner
        stubPromoDescription(promo, "5% off")
        stubPromoMatch(
            promo = promo,
            description = "5% off",
            matched = promo.copy(
                shortDescription = "5% off (live)",
                longDescription = "5% off (live)",
            ),
        )
        every {
            brandPromoDescriptions.getCollectionDescriptionWithLocalDiscount(
                retailer = any(),
                brandPromoCollections = listOf(matchedCollectionForBanner),
                faireFundedPromo = any(),
                localDiscountPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns "Up to 10% off"

        val result = produce(
            catalogPromoCollections = mapOf(brandToken to listOf(collection)),
            promotionalEvent = promotionalEvent(isShowtimeForRetailer = false),
            promotionalEventPromoCollections = mapOf(brandToken to collection),
        ).single()

        assertThat(result.description).isEqualTo("Up to 10% off")
        with(result.promos.single()) {
            assertThat(discountBps).isEqualTo(5_00L)
            assertThat(shortDescription).isEqualTo("5% off (live)")
            assertThat(longDescription).isEqualTo("5% off (live)")
        }
    }

    @Test
    fun `preserves matchedDiscountBps when the matcher populates it for non-retailer sessions`() {
        val promo = marketPromo(token = "bp_1", discountBps = 5_00L)
        val collection = shopwideCollection(promo).copy(promotionalEventType = FAIRE_MARKET_JULY_2025)
        every { brandPromoDiscountMatcher.match(collection, any()) } returns collection
        stubPromoDescription(promo, "5% off")
        stubCollectionDescription("5% off")
        stubPromoMatch(
            promo = promo,
            description = "5% off",
            matched = promo.copy(
                matchedDiscountBps = 5_00L,
                shortDescription = "5% off",
                longDescription = "5% off",
            ),
        )

        val resultPromo = produce(
            catalogPromoCollections = mapOf(brandToken to listOf(collection)),
        ).single().promos.single()

        with(resultPromo) {
            assertThat(discountBps).isEqualTo(5_00L)
            assertThat(matchedDiscountBps).isEqualTo(5_00L)
            assertThat(shortDescription).isEqualTo("5% off")
            assertThat(longDescription).isEqualTo("5% off")
        }
    }

    private fun marketPromo(
        token: String,
        discountBps: Long,
        minimumCents: Long? = null,
    ): BrandPromo = BrandPromo(
        token = token,
        brandToken = brandToken.id,
        discountBps = discountBps,
        minimumCents = minimumCents,
        minimumAmount = minimumCents?.let { usd(it) },
        type = TIERED,
        program = BRAND_PROMOTION,
        promotionalEventType = FAIRE_MARKET_JULY_2025,
    )

    private fun stubPromoDescription(promo: BrandPromo, description: String) {
        every {
            brandPromoDescriptions.getDescription(
                retailer = any(),
                brandPromos = listOf(promo),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns description
    }

    private fun stubPromoMatch(
        promo: BrandPromo,
        description: String,
        matched: BrandPromo = promo.copy(shortDescription = description, longDescription = description),
    ) {
        every {
            brandPromoDiscountMatcher.match(
                promo.copy(shortDescription = description, longDescription = description),
            )
        } returns matched
    }

    private fun stubCollectionDescription(description: String) {
        every {
            brandPromoDescriptions.getCollectionDescriptionWithLocalDiscount(
                retailer = any(),
                brandPromoCollections = any(),
                faireFundedPromo = any(),
                localDiscountPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns description
    }

    private fun produce(
        retailer: LayoutRetailer? = null,
        catalogPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
        promotionalEvent: PromotionalEvent? = null,
        promotionalEventPromoCollections: Map<Token<BRAND>, BrandPromoCollection> = mapOf(),
    ): List<BrandPromoCollection> = producer.produces(
        brandToken = brandToken,
        retailer = retailer,
        catalogPromoCollections = catalogPromoCollections,
        promotionalEvent = promotionalEvent,
        faireFundedPromos = FaireFundedPromosProducer.Result(
            faireFundedPromos = mapOf(),
            europeanLocalDiscountPromos = mapOf(),
        ),
        promotionalEventPromoCollections = promotionalEventPromoCollections,
    )

    private fun promotionalEvent(isShowtimeForRetailer: Boolean): PromotionalEvent = PromotionalEvent(
        isInsiderEarlyAccess = false,
        hasEnded = false,
        response = CurrentPromotionalEventResponse(),
        type = FAIRE_MARKET_JULY_2025,
        eventName = "Faire Market",
        insiderEarlyAccessStartAt = null,
        startAt = DateTime.parse("2026-07-01T00:00:00Z"),
        endAt = DateTime.parse("2026-07-08T00:00:00Z"),
        isShowtimeForRetailer = isShowtimeForRetailer,
        brandPortalLaunchTime = null,
    )

    private fun stubMatcherAndDescriptions(collection: BrandPromoCollection) {
        every { brandPromoDiscountMatcher.match(collection, any()) } returns collection
        every { brandPromoDiscountMatcher.match(any<BrandPromo>()) } answers { firstArg() }
        every {
            brandPromoDescriptions.getDescription(
                retailer = any(),
                brandPromos = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns "15% off"
        every {
            brandPromoDescriptions.getCollectionDescriptionWithLocalDiscount(
                retailer = any(),
                brandPromoCollections = any(),
                faireFundedPromo = any(),
                localDiscountPromo = any(),
                hasInsiderFreeShipping = any(),
            )
        } returns "15% off"
    }

    private fun brandPromoCollection(
        program: BrandPromoCollection.Program,
        audience: BrandPromoCollection.RetailerAudience,
    ): BrandPromoCollection = BrandPromoCollection(
        token = "bpc_${program.name.lowercase()}",
        brandToken = brandToken.id,
        program = program,
        type = TIERED,
        retailerAudience = audience,
        promos = listOf(BrandPromo(token = "bp_1", discountBps = 1500L)),
    )

    private fun shopwideCollection(promo: BrandPromo): BrandPromoCollection =
        brandPromoCollection(program = BRAND_PROMOTION, audience = ALL_RETAILERS).copy(promos = listOf(promo))

    private fun usd(amountCents: Long): FaireMoney = moneyOf(amountCents, CurrencyUnit.USD)
}
