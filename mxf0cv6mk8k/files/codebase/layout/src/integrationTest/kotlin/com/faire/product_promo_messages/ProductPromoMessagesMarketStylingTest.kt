package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.common.PromotionalEventType.FAIRE_FASHION_WEEK_V3
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2026
import com.faire.proto.data.Brand
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.FulfilledByFaireStatusType.NOT_ENROLLED
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.MARKET_PROMO
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val ORANGE_COLOUR = "7D3E1E"
private const val EVENT_TEXT_COLOUR = "FFFFFF"
private const val EVENT_BACKGROUND_COLOUR = "000000"
private const val EVENT_IMAGE_URL = "https://cdn.faire.com/market-icon.png"
private const val PROMO_MINIMUM_CENTS = 10_00L
private const val PROMO_DISCOUNT_BPS = 1_000L
private val RETAILER_CREATED_AT = DateTime(2026, 3, 4, 5, 6)

private val EVENT_STYLE = CurrentPromotionalEventResponse.PromotionalEvent.Style(
    textColor = EVENT_TEXT_COLOUR,
    backgroundColor = EVENT_BACKGROUND_COLOUR,
    imageUrl = EVENT_IMAGE_URL,
)

/**
 * Covers the market-promo half of the brand promo message: whether a promo is typed `MARKET_PROMO` and carries the
 * promotional event's styling, or stays a plain `BRAND_PROMO`.
 *
 * The Layout port substitutes `PromotionalEventCatalogBrandPromoCollectionCache` for the monolith's
 * `BrandPromoCollectionService`, so the "brand is in the market" lookup runs against different code here. These
 * tests drive the real cache off replicated promo collections, which is what makes that substitution observable —
 * the pure styling branches are pinned separately in `ProductMessageStyleResolverTest`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesMarketStylingTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var service: ProductPromoMessagesService

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `a market promo message carries the promotional event styling`() {
        givenPromotionalEvent(FAIRE_MARKET_JULY_2026)
        val fixture = givenBrandInTheMarket(FAIRE_MARKET_JULY_2026)

        val message = promoMessage(fixture)

        with(message) {
            assertThat(type).isEqualTo(MARKET_PROMO)
            assertThat(textColor).isEqualTo(EVENT_TEXT_COLOUR)
            assertThat(backgroundColor).isEqualTo(EVENT_BACKGROUND_COLOUR)
            assertThat(iconUrl).isEqualTo(EVENT_IMAGE_URL)
        }
    }

    /**
     * The discriminating case for the cache substitution: the event is live and styled, and the only thing that
     * differs is whether this brand has a promo collection attached to it. Asserting the event styling alone would
     * pass even if the brand lookup were dropped entirely.
     */
    @Test
    fun `a regular promo during a market event is not market styled`() {
        givenPromotionalEvent(FAIRE_MARKET_JULY_2026)
        val fixture = givenBrandWithPlainPromo()

        val message = promoMessage(fixture)

        assertBrandPromoStyle(message)
    }

    /**
     * Outside the retailer's showtime a market promo is not merely unstyled — it is not exposed at all, so the
     * brand gets no promo message on either type. The showtime clause of the styling decision itself is pinned
     * directly in `ProductMessageStyleResolverTest`; what this covers is that nothing leaks the upcoming market
     * promo to a retailer still in the insider early-access window.
     */
    @Test
    fun `a market promo outside the retailer's showtime produces no promo message`() {
        givenPromotionalEvent(FAIRE_MARKET_JULY_2026, startAt = clock.currentDateTime().plusDays(1))
        val fixture = givenBrandInTheMarket(FAIRE_MARKET_JULY_2026)

        assertThat(promoMessages(fixture).map { it.type })
            .doesNotContain(MARKET_PROMO, BRAND_PROMO)
    }

    @Test
    fun `a promo is not market styled when the live event is not a market event`() {
        givenPromotionalEvent(FAIRE_FASHION_WEEK_V3)
        val fixture = givenBrandInTheMarket(FAIRE_FASHION_WEEK_V3)

        val message = promoMessage(fixture)

        assertBrandPromoStyle(message)
    }

    @Test
    fun `a promo outside any promotional event uses sale orange`() {
        val fixture = givenBrandWithPlainPromo()

        val message = promoMessage(fixture)

        assertBrandPromoStyle(message)
    }

    private fun assertBrandPromoStyle(message: InformationMessage) {
        with(message) {
            assertThat(type).isEqualTo(BRAND_PROMO)
            assertThat(textColor).isEqualTo(ORANGE_COLOUR)
            assertThat(backgroundColor).isNull()
            assertThat(iconUrl).isNull()
        }
    }

    private fun promoMessage(fixture: PromoFixture): InformationMessage =
        promoMessages(fixture).single { it.type == MARKET_PROMO || it.type == BRAND_PROMO }

    private fun promoMessages(fixture: PromoFixture): List<InformationMessage> =
        service.getProductPromoMessages(
            retailer = fixture.retailer,
            productToken = fixture.productToken,
            brand = fixture.brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
        ).messages

    private fun givenPromotionalEvent(
        eventType: PromotionalEventType,
        startAt: DateTime = clock.currentDateTime().minusHours(1),
    ) {
        testSetupHelper.createPromotionalEvent(
            overrideLegacyEventType = eventType,
            startAt = startAt,
            endAt = startAt.plusDays(3),
            mainStyle = EVENT_STYLE,
        )
    }

    private fun givenBrandInTheMarket(eventType: PromotionalEventType): PromoFixture {
        val fixture = newBrandAndRetailer()
        testSetupHelper.createMarketPromoCollection(
            brandToken = fixture.brandToken,
            overrideLegacyEventType = eventType,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(PROMO_MINIMUM_CENTS, USD),
                    discountBps = PROMO_DISCOUNT_BPS,
                ),
            ),
        )
        return fixture
    }

    private fun givenBrandWithPlainPromo(): PromoFixture {
        val fixture = newBrandAndRetailer()
        testSetupHelper.createBrandPromoCollection(
            brandToken = fixture.brandToken,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(PROMO_MINIMUM_CENTS, USD),
                    discountBps = PROMO_DISCOUNT_BPS,
                ),
            ),
        )
        return fixture
    }

    private fun newBrandAndRetailer(): PromoFixture {
        val retailerToken = Token.generate<RETAILER>()
        sessionDataProvider.setRetailerUser(retailerToken = retailerToken)

        val brandEvent = testSetupHelper.createBrand(
            basedInCountry = Country.USA,
            shipsFromCountry = Country.USA,
        )
        val productEvent = testSetupHelper.createProductForBrand(brandToken = brandEvent.token)

        return PromoFixture(
            brandToken = brandEvent.token,
            productToken = productEvent.token,
            retailer = Retailer(
                token = retailerToken.id,
                country = "USA",
                currency = USD.code,
                createdAt = RETAILER_CREATED_AT.millis,
            ),
            brand = Brand(
                token = brandEvent.token.id,
                name = "Test Brand",
                fulfilledByFaireStatus = NOT_ENROLLED,
            ),
        )
    }

    private data class PromoFixture(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val retailer: Retailer,
        val brand: Brand,
    )
}
