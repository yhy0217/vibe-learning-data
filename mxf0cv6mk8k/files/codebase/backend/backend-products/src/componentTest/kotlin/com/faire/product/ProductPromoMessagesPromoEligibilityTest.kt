package com.faire.product

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.carts.CartClient
import com.faire.carts.LeanCart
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
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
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

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesPromoEligibilityTest {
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
    private val retailerWithoutCart = retailer.copy(activeCartToken = null)

    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val cartClient = mockk<CartClient>()
    private val wireCache = mockk<WireCache>()

    @Before
    fun setUp() {
        every {
            brandPromoDescriptions.getDescriptionWithAppliedPromo(
                retailer = any(),
                brandPromoDetails = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
                showFreeShippingOrderMinimum = any(),
            )
        } answers {
            val details = secondArg<List<BrandPromoDescriptions.BrandPromoDetails>>()
            details.takeIf { it.isNotEmpty() }?.joinToString(" + ") { describe(it) }
        }
        every { brandPromoDiscountMatcher.match(any<BrandPromo>(), any(), any()) } answers { firstArg() }
        every { cartClient.fetchByToken(cartToken, any()) } returns LeanCart(
            token = cartToken,
            active = true,
            createdAt = DateTime.parse("2026-01-01T00:00:00Z"),
            requestedShipDates = mapOf(),
            brandTokenToBrandCarts = mapOf(),
            items = listOf(),
            retailerToken = retailerToken,
            isForPurchaseOrder = false,
            version = 1L,
        )
    }

    private fun describe(details: BrandPromoDescriptions.BrandPromoDetails): String =
        describeTier(details.maxPromoTierMatched.minimumCents, details.maxPromoTierMatched.shipAvailability)

    private fun describeTier(minimumCents: Long?, shipAvailability: ProductShipAvailability?): String =
        "tier(min=$minimumCents, ship=$shipAvailability)"

    private fun promo(shipAvailability: ProductShipAvailability?, minimumCents: Long = 500_00L): BrandPromo =
        BrandPromo(
            minimumCents = minimumCents,
            discountBps = 10_00L,
            shipAvailability = shipAvailability,
        )

    private fun givenBrandPromos(vararg promos: BrandPromo) {
        every {
            brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
                brandToken = brandToken,
                retailerToken = retailerToken,
            )
        } returns listOf(
            BrandPromoCollection(token = Token.generate<BRAND_PROMO_COLLECTION>().id, promos = promos.toList()),
        )
    }

    private fun givenProduct(preorderableOptions: Long, immediatelyOrderableOptions: Long) {
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
            productOrderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = preorderableOptions,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptions,
            ),
        )
    }

    private fun promoMessageText(promoRetailer: Retailer = retailer): String? {
        val service = ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            brandPromoDescriptions = brandPromoDescriptions,
            brandPromoDiscountMatcher = brandPromoDiscountMatcher,
            cartClient = cartClient,
            wireCache = wireCache,
        )
        return service.getProductPromoMessages(
            retailer = promoRetailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages.singleOrNull { it.type == BRAND_PROMO }?.text
    }

    @Test
    fun `asap only promo is dropped for a fully preorderable product`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS))

        assertThat(promoMessageText()).isNull()
    }

    @Test
    fun `asap only discounted promo is dropped for a fully preorderable product`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED))

        assertThat(promoMessageText()).isNull()
    }

    @Test
    fun `all products promo is kept for a fully preorderable product`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(promo(ALL_PRODUCTS))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ALL_PRODUCTS))
    }

    @Test
    fun `asap only discounted promo is dropped for a mixed orderability product`() {
        givenProduct(preorderableOptions = 2L, immediatelyOrderableOptions = 3L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED))

        assertThat(promoMessageText()).isNull()
    }

    @Test
    fun `asap only promo is kept for a mixed orderability product`() {
        givenProduct(preorderableOptions = 2L, immediatelyOrderableOptions = 3L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ONLY_IMMEDIATE_PRODUCTS))
    }

    @Test
    fun `asap only promo is kept for an immediately orderable product`() {
        givenProduct(preorderableOptions = 0L, immediatelyOrderableOptions = 5L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ONLY_IMMEDIATE_PRODUCTS))
    }

    @Test
    fun `asap only discounted promo is kept for an immediately orderable product`() {
        givenProduct(preorderableOptions = 0L, immediatelyOrderableOptions = 5L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED))
    }

    @Test
    fun `all products promo is kept for an immediately orderable product`() {
        givenProduct(preorderableOptions = 0L, immediatelyOrderableOptions = 5L)
        givenBrandPromos(promo(ALL_PRODUCTS))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ALL_PRODUCTS))
    }

    @Test
    fun `all products promo is kept for a mixed orderability product`() {
        givenProduct(preorderableOptions = 2L, immediatelyOrderableOptions = 3L)
        givenBrandPromos(promo(ALL_PRODUCTS))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ALL_PRODUCTS))
    }

    @Test
    fun `promo collection survives when only some of its promos are filtered out`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(
            promo(ONLY_IMMEDIATE_PRODUCTS, minimumCents = 200_00L),
            promo(ALL_PRODUCTS, minimumCents = 500_00L),
        )

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ALL_PRODUCTS))
    }

    @Test
    fun `surviving message is formatted from the filtered out tier when it is the highest`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(
            promo(ALL_PRODUCTS, minimumCents = 200_00L),
            promo(ONLY_IMMEDIATE_PRODUCTS, minimumCents = 500_00L),
        )

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, ONLY_IMMEDIATE_PRODUCTS))
    }

    @Test
    fun `promo collection is dropped when every one of its promos is filtered out`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(
            promo(ONLY_IMMEDIATE_PRODUCTS, minimumCents = 200_00L),
            promo(ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED, minimumCents = 500_00L),
        )

        assertThat(promoMessageText()).isNull()
    }

    @Test
    fun `promo message works when productShipAvailability is null`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(promo(shipAvailability = null))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, null))
    }

    @Test
    fun `promo with null productShipAvailability is kept for a mixed orderability product`() {
        givenProduct(preorderableOptions = 2L, immediatelyOrderableOptions = 3L)
        givenBrandPromos(promo(shipAvailability = null))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, null))
    }

    @Test
    fun `promo with null productShipAvailability is kept for an immediately orderable product`() {
        givenProduct(preorderableOptions = 0L, immediatelyOrderableOptions = 5L)
        givenBrandPromos(promo(shipAvailability = null))

        assertThat(promoMessageText()).isEqualTo(describeTier(500_00L, null))
    }

    @Test
    fun `asap only promo is not filtered for a retailer without an active cart`() {
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenBrandPromos(promo(ONLY_IMMEDIATE_PRODUCTS))

        assertThat(promoMessageText(retailerWithoutCart))
            .isEqualTo(describeTier(500_00L, ONLY_IMMEDIATE_PRODUCTS))
    }
}
