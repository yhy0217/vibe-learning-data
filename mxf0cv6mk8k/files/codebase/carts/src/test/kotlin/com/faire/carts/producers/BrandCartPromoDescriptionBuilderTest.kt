package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoCalculator
import com.faire.brand.promos.BrandPromoDescriptionsV2
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.brand.promos.TestCartPromoFixtures
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.carts.CartPromoDescriptions
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.localization.StringTranslator
import com.faire.proto.carts.PromoDescription
import com.faire.proto.data.BrandPromoCollection
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandCartPromoDescriptionBuilderTest {
    private val settings = mockk<Settings>()
    private val tieredBrandPromoSelector = mockk<TieredBrandPromoSelector>()
    private val cartPromoDescriptions = mockk<CartPromoDescriptions>()
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val brandPromoCalculator = mockk<BrandPromoCalculator>()
    private val brandPromoDescriptionsV2 = mockk<BrandPromoDescriptionsV2>()
    private val stringTranslator = mockk<StringTranslator>()
    private val cartPromoTextBuilder = TestCartPromoFixtures.cartPromoTextBuilder(stringTranslator)

    private val builder = BrandCartPromoDescriptionBuilder(
        settings = settings,
        tieredBrandPromoSelector = tieredBrandPromoSelector,
        cartPromoDescriptions = cartPromoDescriptions,
        brandPromoDiscountMatcher = brandPromoDiscountMatcher,
        brandPromoCalculator = brandPromoCalculator,
        brandPromoDescriptionsV2 = brandPromoDescriptionsV2,
        cartPromoTextBuilder = cartPromoTextBuilder,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val cartRetailer = mockk<CartRetailer>(relaxed = true) {
        every { token } returns retailerToken
    }
    private val promoCollection = BrandPromoCollection(
        token = "bpc_1",
        type = BrandPromoCollection.Type.TIERED,
        program = BrandPromoCollection.Program.BRAND_PROMOTION,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(any<RetailerSessionData>(), ENABLE_CART_PROMO_IMPROVEMENTS_260506) } returns false
        every { settings.get(any<RetailerSessionData>(), ENABLE_ON_SALE_CART_PRIORITIZATION_261202) } returns true

        every { tieredBrandPromoSelector.getSubtotalToSelectBrandPromo(any(), any(), any()) } returns moneyOf(5000, USD)
        every { brandPromoDiscountMatcher.matchForRetailer(any(), any<BrandPromoCollection>()) } answers { secondArg() }
        every { brandPromoCalculator.getEarnedPromo(any(), any()) } returns null
        every {
            cartPromoDescriptions.getActionablePromoText(any(), any(), any(), any(), any())
        } returns ACTION_PROMO_TEXT
        every {
            cartPromoDescriptions.getEarnedPromoText(any(), any(), any(), any())
        } returns EARNED_PROMO_TEXT
        every {
            brandPromoDescriptionsV2.getBrandPromoDiscountProductText(
                brandToken = any(),
                promoInfo = any(),
                insiderBenefits = any(),
                brandPromoRetailer = any(),
                promoProductShipAvailabilitiesToInclude = any(),
                freeShippingReason = any(),
                dedupFreeShipping = any(),
            )
        } returns STATIC_PROMO_TEXT

        every { stringTranslator.get("cart.promo_status.new") } returns "New"
        every {
            stringTranslator.get(
                "brand_view.brand_promo.days_remaining",
                mapOf("count" to 2L),
            )
        } returns "2 days left"
        every {
            stringTranslator.get(
                "cart.promo_status.tile_label",
                any<Map<String, Any>>(),
            )
        } answers {
            val args = secondArg<Map<String, Any>>()
            "${args["status"]} · ${args["promoDescription"]}"
        }
    }

    @Test
    fun `prefixes actionPromoOrMinimumDescription for ENDING_SOON without recording XP assignment`() {
        val result = build(
            cartPromoStatus = CartPromoStatus(status = PromoStatus.ENDING_SOON, daysLeft = 2),
        )

        assertThat(result.actionPromoOrMinimumDescription)
            .isEqualTo("2 days left · $ACTION_PROMO_TEXT")
        assertThat(result.earnedPromoOrMinimumDescription)
            .isEqualTo(EARNED_PROMO_TEXT)
        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ENABLE_ON_SALE_CART_PRIORITIZATION_261202)
        }
    }

    @Test
    fun `prefixes actionPromoOrMinimumDescription for NEW promo status`() {
        val result = build(
            cartPromoStatus = CartPromoStatus(status = PromoStatus.NEW),
        )

        assertThat(result.actionPromoOrMinimumDescription)
            .isEqualTo("New · $ACTION_PROMO_TEXT")
        assertThat(result.earnedPromoOrMinimumDescription)
            .isEqualTo(EARNED_PROMO_TEXT)
    }

    @Test
    fun `leaves actionPromoOrMinimumDescription unprefixed for REGULAR promo status`() {
        val result = build(
            cartPromoStatus = CartPromoStatus(status = PromoStatus.REGULAR),
        )

        assertThat(result.actionPromoOrMinimumDescription)
            .isEqualTo(ACTION_PROMO_TEXT)
    }

    @Test
    fun `leaves actionPromoOrMinimumDescription unprefixed when setting is disabled`() {
        every { settings.get(any<RetailerSessionData>(), ENABLE_ON_SALE_CART_PRIORITIZATION_261202) } returns false

        val result = build(
            cartPromoStatus = CartPromoStatus(status = PromoStatus.ENDING_SOON, daysLeft = 2),
        )

        assertThat(result.actionPromoOrMinimumDescription)
            .isEqualTo(ACTION_PROMO_TEXT)
    }

    @Test
    fun `prefixes static below-minimum actionPromoOrMinimumDescription when all shipments are below minimum`() {
        val belowMinimumStats = mockk<BrandStats>(relaxed = true) {
            every { brandToken } returns this@BrandCartPromoDescriptionBuilderTest.brandToken
            every { hasShipmentsAllBelowMinimum() } returns true
            every { promoSelectionItemTotal() } returns moneyOf(5000, USD)
            every { promoSelectionAvailableToShipTotal() } returns moneyOf(5000, USD)
        }

        val result = build(
            brandStats = belowMinimumStats,
            cartPromoStatus = CartPromoStatus(status = PromoStatus.ENDING_SOON, daysLeft = 2),
        )

        assertThat(result.actionPromoOrMinimumDescription)
            .isEqualTo("2 days left · $STATIC_PROMO_TEXT")
        assertThat(result.earnedPromoOrMinimumDescription)
            .isEqualTo(EARNED_PROMO_TEXT)
    }

    private fun build(
        brandStats: BrandStats = mockk(relaxed = true) {
            every { brandToken } returns this@BrandCartPromoDescriptionBuilderTest.brandToken
            every { hasShipmentsAllBelowMinimum() } returns false
            every { promoSelectionItemTotal() } returns moneyOf(5000, USD)
            every { promoSelectionAvailableToShipTotal() } returns moneyOf(5000, USD)
        },
        cartPromoStatus: CartPromoStatus? = null,
    ): PromoDescription {
        return builder.build(
            retailer = cartRetailer,
            retailerSessionData = retailerSessionData,
            promoCollections = listOf(promoCollection),
            faireFundedPromo = null,
            brandStats = brandStats,
            hasFreeShipping = false,
            hasInsiderFreeShipping = false,
            cartPromoStatus = cartPromoStatus,
        )
    }
}

private const val ACTION_PROMO_TEXT = "Spend $50 more for 10% off"
private const val EARNED_PROMO_TEXT = "You unlocked 5% off"
private const val STATIC_PROMO_TEXT = "Up to 10% off"
