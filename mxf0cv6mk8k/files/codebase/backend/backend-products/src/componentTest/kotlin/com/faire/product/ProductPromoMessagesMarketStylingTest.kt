package com.faire.product

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.FaireFundedPromo.PromoType.F14
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.MARKET_PROMO
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.Settings
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val ORANGE_COLOUR = "7D3E1E"
private const val EVENT_TEXT_COLOUR = "FFFFFF"
private const val EVENT_BACKGROUND_COLOUR = "000000"
private const val EVENT_IMAGE_URL = "https://cdn.faire.com/market-icon.png"

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesMarketStylingTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BackendTestSettingsModule())
        .build()

    @Inject private lateinit var settings: Settings

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val cartToken = Token.generate<CART>()

    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val retailer = Retailer(
        token = retailerToken.id,
        createdAt = 1L,
        country = "USA",
        activeCartToken = cartToken.id,
    )

    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val brandPromoCollectionService = mockk<BrandPromoCollectionService>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val wireCache = mockk<WireCache>()

    private val promoCollection = BrandPromoCollection(
        token = Token.generate<BRAND_PROMO_COLLECTION>().id,
        promos = listOf(BrandPromo(minimumCents = 500_00L, shipAvailability = ALL_PRODUCTS)),
    )

    @Before
    fun setUp() {
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
        )
        every {
            brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
                brandToken = any(),
                retailerToken = any(),
            )
        } returns listOf(promoCollection)
        every { brandPromoDiscountMatcher.match(any<BrandPromo>(), any(), any()) } answers { firstArg() }
        every {
            brandPromoDescriptions.getDescriptionWithAppliedPromo(
                retailer = any(),
                brandPromoDetails = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
                showFreeShippingOrderMinimum = any(),
            )
        } returns "Up to 20% off"
        givenFaireFundedPromo(null)
        givenBrandHasMarketPromo(true)
        givenPromotionalEvent(null)
    }

    private fun givenFaireFundedPromo(promo: FaireFundedPromo?) {
        every {
            faireFundedPromoService.getFaireFundedPromos(brandTokens = any(), retailer = any())
        } returns if (promo == null) mapOf() else mapOf(brandToken to promo)
    }

    private fun givenBrandHasMarketPromo(hasMarketPromo: Boolean) {
        every {
            brandPromoCollectionService.getEligiblePromoCollectionOfBrandForNextOrActivePromotionalEventFromCache(
                brandToken = any(),
                retailer = any(),
            )
        } returns if (hasMarketPromo) promoCollection else null
    }

    private fun givenPromotionalEvent(
        type: PromotionalEventType?,
        isShowtimeForRetailer: Boolean = true,
        hasEventResponse: Boolean = true,
    ) {
        val event = type?.let {
            NullablePromotionalEvent.PromotionalEvent(
                isInsiderEarlyAccess = false,
                hasEnded = false,
                response = CurrentPromotionalEventResponse(
                    event = if (hasEventResponse) {
                        CurrentPromotionalEventResponse.PromotionalEvent(
                            mainStyle = CurrentPromotionalEventResponse.PromotionalEvent.Style(
                                textColor = EVENT_TEXT_COLOUR,
                                backgroundColor = EVENT_BACKGROUND_COLOUR,
                                imageUrl = EVENT_IMAGE_URL,
                            ),
                        )
                    } else {
                        null
                    },
                ),
                type = it,
                eventName = "Test Market",
                insiderEarlyAccessStartAt = null,
                startAt = DateTime.parse("2026-07-01T00:00:00Z"),
                endAt = DateTime.parse("2026-07-31T00:00:00Z"),
                isShowtimeForRetailer = isShowtimeForRetailer,
                brandPortalLaunchTime = null,
            )
        }
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns
            NullablePromotionalEvent(event)
    }

    private fun promoMessage(): InformationMessage {
        val service = ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            brandPromoCollectionService = brandPromoCollectionService,
            brandPromoDescriptions = brandPromoDescriptions,
            brandPromoDiscountMatcher = brandPromoDiscountMatcher,
            faireFundedPromoService = faireFundedPromoService,
            nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
            wireCache = wireCache,
        )
        return service.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages.single { it.type == MARKET_PROMO || it.type == BRAND_PROMO }
    }

    @Test
    fun `market promo message contains correct style attributes`() {
        givenPromotionalEvent(PromotionalEventType.FAIRE_MARKET_JULY_2026)

        val message = promoMessage()

        assertThat(message.type).isEqualTo(MARKET_PROMO)
        assertThat(message.textColor).isEqualTo(EVENT_TEXT_COLOUR)
        assertThat(message.backgroundColor).isEqualTo(EVENT_BACKGROUND_COLOUR)
        assertThat(message.iconUrl).isEqualTo(EVENT_IMAGE_URL)
    }

    @Test
    fun `regular promo during market uses sale orange`() {
        givenPromotionalEvent(PromotionalEventType.FAIRE_MARKET_JULY_2026)
        givenBrandHasMarketPromo(false)

        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
        assertThat(message.backgroundColor).isNull()
        assertThat(message.iconUrl).isNull()
    }

    @Test
    fun `promo is not market styled when the event is not showtime for the retailer`() {
        givenPromotionalEvent(PromotionalEventType.FAIRE_MARKET_JULY_2026, isShowtimeForRetailer = false)

        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
        assertThat(message.backgroundColor).isNull()
        assertThat(message.iconUrl).isNull()
    }

    @Test
    fun `promo is not market styled when the event is not a market event`() {
        givenPromotionalEvent(PromotionalEventType.FAIRE_FASHION_WEEK_V3)

        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
        assertThat(message.backgroundColor).isNull()
        assertThat(message.iconUrl).isNull()
    }

    @Test
    fun `promo is not market styled when the promotional event carries no event response`() {
        givenPromotionalEvent(PromotionalEventType.FAIRE_MARKET_JULY_2026, hasEventResponse = false)

        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
        assertThat(message.backgroundColor).isNull()
        assertThat(message.iconUrl).isNull()
    }

    @Test
    fun `promo outside of any promotional event uses sale orange`() {
        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
        assertThat(message.backgroundColor).isNull()
        assertThat(message.iconUrl).isNull()
    }

    @Test
    fun `f14 faire funded promo uses the orange text colour`() {
        givenFaireFundedPromo(FaireFundedPromo(promoType = F14))

        val message = promoMessage()

        assertThat(message.type).isEqualTo(BRAND_PROMO)
        assertThat(message.textColor).isEqualTo(ORANGE_COLOUR)
    }
}
