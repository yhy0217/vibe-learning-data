package com.faire.product_detail_page.producers

import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.CorePromotionalEventCacheModule
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FakeBrandPromoDiscountMatcherRetailerLoader
import com.faire.brand.promos.LayoutPromotionalDiscountMatchingCapsCacheDataLoader
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoopPromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.PromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.RealBrandPromoDescriptions
import com.faire.brand.promos.RealBrandPromoDiscountMatcher
import com.faire.brand.promos.TestDiscountMatchingCapsCalculatorModule
import com.faire.brand.promos.fromLayoutRetailer
import com.faire.brand.promos.getFeaturedPromotionalEventType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutComponentTestModule
import com.faire.localization.StringTranslator
import com.faire.orders.FakeRetailerOrderedBrandsCacheDataLoader
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.orders.RetailerOrderedBrandsCacheModule
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.promotional_events.PromotionalEventSetting.PROMOTIONAL_EVENT_OPENING_ORDER_DISCOUNT_BPS
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.FaireFundedPromo.PromoType
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.FakeCoreInsiderEligibilityService
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_FEATURED_EVENT_MATCH_CAP_BPS = 5_00L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandActivePromosProducerDiscountMatchingTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                LayoutComponentTestModule(
                    installSettingsModules = true,
                    installFakeMoneyChanger = true,
                ),
            )
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(RetailerOrderedBrandsCacheModule)
            install(CorePromotionalEventsModule)
            install(CorePromotionalEventCacheModule)
            install(TestDiscountMatchingCapsCalculatorModule)
            bind<BrandPromoDiscountMatcher>().to<RealBrandPromoDiscountMatcher>()
            bind<BrandPromoDescriptions>().to<RealBrandPromoDescriptions>()
            bind<BrandPromoDiscountMatcher.RetailerLoader>().to<FakeBrandPromoDiscountMatcherRetailerLoader>()
            bind<PromotionalEventFilterCriteriaProvider>().to<NoopPromotionalEventFilterCriteriaProvider>()
            bind<PromotionalDiscountMatchingCapsProvider.DataLoader>()
                .to<LayoutPromotionalDiscountMatchingCapsCacheDataLoader>()
            bind<RetailerOrderedBrandsCache.DataLoader>().to<FakeRetailerOrderedBrandsCacheDataLoader>()
            bind<CoreInsiderEligibilityService>().to<FakeCoreInsiderEligibilityService>()
            bind<StringTranslator>().toInstance(FakeEnglishStringTranslator())
            bind<UserSessionCurrencyProvider>().toInstance(FakeUserSessionCurrencyProvider())
        }
    }

    @Inject
    private lateinit var producer: BrandActivePromosProducer

    @Inject
    private lateinit var nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher

    @Inject
    private lateinit var brandPromoDiscountMatcherRetailerLoader: FakeBrandPromoDiscountMatcherRetailerLoader

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val featuredEventType = PromotionalEventType.getFeaturedPromotionalEventType()

    @BeforeEach
    fun setUp() {
        val now = clock.currentDateTime()
        settingsMutator.writeSingleValue(
            ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            listOf(
                CurrentPromotionalEventResponse(
                    startAt = now.minusDays(1).millis,
                    endAt = now.plusDays(6).millis,
                    event = CurrentPromotionalEventResponse.PromotionalEvent(
                        eventType = featuredEventType,
                        eventName = "Faire Market",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `leaves non-market brand promo discount and descriptions unmatched during Faire Market showtime`() {
        val collection = brandPromoCollection(promotionalEventType = null, discountBps = 5_00L)

        val promo = produceActivePromo(catalogPromoCollections = mapOf(brandToken to listOf(collection)))

        assertPromoDescription(promo, expectedDiscountBps = 5_00L, expectedDescription = "5% off")
    }

    @Test
    fun `matches Faire Market promo discount in full when below the default match cap`() {
        val discountBps = 3_00L
        val collection = brandPromoCollection(promotionalEventType = featuredEventType, discountBps = discountBps)

        val promo = produceActivePromo(promotionalEventPromoCollections = mapOf(brandToken to collection))

        assertPromoDescription(
            promo,
            expectedDiscountBps = discountBps + minOf(discountBps, DEFAULT_FEATURED_EVENT_MATCH_CAP_BPS),
            expectedDescription = "6% off",
        )
    }

    @Test
    fun `clamps Faire Market promo match to the default match cap when above cap`() {
        val discountBps = 8_00L
        val collection = brandPromoCollection(promotionalEventType = featuredEventType, discountBps = discountBps)

        val promo = produceActivePromo(promotionalEventPromoCollections = mapOf(brandToken to collection))

        assertPromoDescription(
            promo,
            expectedDiscountBps = discountBps + minOf(discountBps, DEFAULT_FEATURED_EVENT_MATCH_CAP_BPS),
            expectedDescription = "13% off",
        )
    }

    @Test
    fun `includes faireFundedPromo in promo and collection descriptions when promo is not matched`() {
        val collection = brandPromoCollection(promotionalEventType = null, discountBps = 5_00L)
        val faireFundedPromo = FaireFundedPromo(
            percentBps = 20_00L,
            promoType = PromoType.OPENING_ORDER_DISCOUNT,
        )

        val activeCollection = produceActivePromoCollection(
            catalogPromoCollections = mapOf(brandToken to listOf(collection)),
            faireFundedPromo = faireFundedPromo,
        )

        assertThat(activeCollection.description).isEqualTo("25% off")
        assertPromoDescription(
            activeCollection.promos.single(),
            expectedDiscountBps = 5_00L,
            expectedDescription = "25% off",
        )
    }

    @Test
    fun `matches monolith filter parity by regenerating showtime promo description without faireFundedPromo`() {
        val discountBps = 5_00L
        val collection = brandPromoCollection(promotionalEventType = featuredEventType, discountBps = discountBps)
        val faireFundedPromo = FaireFundedPromo(
            percentBps = 20_00L,
            promoType = PromoType.OPENING_ORDER_DISCOUNT,
        )

        val promo = produceActivePromo(
            promotionalEventPromoCollections = mapOf(brandToken to collection),
            faireFundedPromo = faireFundedPromo,
        )

        assertPromoDescription(
            promo,
            expectedDiscountBps = discountBps + minOf(discountBps, DEFAULT_FEATURED_EVENT_MATCH_CAP_BPS),
            expectedDescription = "10% off",
        )
    }

    @Test
    fun `adds opening-order bonus on top of showtime discount match for logged-in first-order retailer`() {
        val discountBps = 3_00L
        val openingOrderBonusBps = 2_00L
        val retailerToken = Token.generate<RETAILER>()
        val retailer = LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
            lastOrderedAtMillis = clock.currentDateTime().minusDays(10).millis,
        )
        brandPromoDiscountMatcherRetailerLoader.retailer =
            BrandPromoDescriptionsRetailer.fromLayoutRetailer(retailer)
        settingsMutator.writeSingleValue(PROMOTIONAL_EVENT_OPENING_ORDER_DISCOUNT_BPS, openingOrderBonusBps)
        val collection = brandPromoCollection(promotionalEventType = featuredEventType, discountBps = discountBps)

        val promo = produceActivePromo(
            retailer = retailer,
            promotionalEventPromoCollections = mapOf(brandToken to collection),
        )

        assertPromoDescription(
            promo,
            expectedDiscountBps = discountBps + minOf(discountBps, DEFAULT_FEATURED_EVENT_MATCH_CAP_BPS) +
                openingOrderBonusBps,
            expectedDescription = "8% off",
        )
    }

    private fun produceActivePromo(
        retailer: LayoutRetailer? = null,
        catalogPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
        promotionalEventPromoCollections: Map<Token<BRAND>, BrandPromoCollection> = mapOf(),
        faireFundedPromo: FaireFundedPromo? = null,
    ): BrandPromo = produceActivePromoCollection(
        retailer = retailer,
        catalogPromoCollections = catalogPromoCollections,
        promotionalEventPromoCollections = promotionalEventPromoCollections,
        faireFundedPromo = faireFundedPromo,
    ).promos.single()

    private fun produceActivePromoCollection(
        retailer: LayoutRetailer? = null,
        catalogPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
        promotionalEventPromoCollections: Map<Token<BRAND>, BrandPromoCollection> = mapOf(),
        faireFundedPromo: FaireFundedPromo? = null,
    ): BrandPromoCollection = producer.produces(
        brandToken = brandToken,
        retailer = retailer,
        catalogPromoCollections = catalogPromoCollections,
        promotionalEvent = nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent,
        faireFundedPromos = FaireFundedPromosProducer.Result(
            faireFundedPromos = faireFundedPromo?.let { mapOf(brandToken to it) } ?: mapOf(),
            europeanLocalDiscountPromos = mapOf(),
        ),
        promotionalEventPromoCollections = promotionalEventPromoCollections,
    ).single()

    private fun assertPromoDescription(
        promo: BrandPromo,
        expectedDiscountBps: Long,
        expectedDescription: String,
    ) {
        with(promo) {
            assertThat(discountBps).isEqualTo(expectedDiscountBps)
            assertThat(shortDescription).isEqualTo(expectedDescription)
            assertThat(longDescription).isEqualTo(expectedDescription)
        }
    }

    private fun brandPromoCollection(
        promotionalEventType: PromotionalEventType?,
        discountBps: Long,
    ): BrandPromoCollection = BrandPromoCollection(
        token = Token.generate<BRAND_PROMO_COLLECTION>().id,
        brandToken = brandToken.id,
        program = BRAND_PROMOTION,
        type = TIERED,
        retailerAudience = ALL_RETAILERS,
        promotionalEventType = promotionalEventType,
        promos = listOf(
            BrandPromo(
                token = Token.generate<BRAND_PROMO>().id,
                brandToken = brandToken.id,
                discountBps = discountBps,
                type = TIERED,
                program = BRAND_PROMOTION,
                promotionalEventType = promotionalEventType,
            ),
        ),
    )
}
