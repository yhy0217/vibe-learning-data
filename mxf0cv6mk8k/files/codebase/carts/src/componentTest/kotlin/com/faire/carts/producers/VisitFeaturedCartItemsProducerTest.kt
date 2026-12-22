package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandCartsByBrandTokensParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.VisitFeaturedCartItemCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemsProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(FakeCaffeineProviderModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    @Inject
    private lateinit var visitFeaturedCartItemCache: VisitFeaturedCartItemCache

    @Inject
    private lateinit var visitFeaturedCartItemsProducer: VisitFeaturedCartItemsProducer

    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate(), visitId = "s_session::1000")
    private val itemPrices = mutableMapOf<Token<CART_ITEM>, CartItemPriceInfo>()

    @Test
    fun `a fresh load reads the stored item of a brand with several shipments`() {
        val rememberedItem = preorderItem()
        val brandCart = brandCart()
        remember(brandCart, rememberedItem)

        val visitFeaturedCartItems = produce(mapOf(brandCart to brandStats(brandCart, inStockItem(), rememberedItem)))

        assertThat(visitFeaturedCartItems.cartItemTokenByBrand).containsExactlyEntriesOf(
            mapOf(brandCart.brandToken() to rememberedItem.token()),
        )
    }

    @Test
    fun `a fresh load does not read the stored item of a brand with one shipment`() {
        val rememberedItem = inStockItem()
        val brandCart = brandCart()
        remember(brandCart, rememberedItem)

        val visitFeaturedCartItems = produce(mapOf(brandCart to brandStats(brandCart, rememberedItem)))

        assertThat(visitFeaturedCartItems.cartItemTokenByBrand).isEmpty()
    }

    @Test
    fun `an update does not read the stored item`() {
        val rememberedItem = preorderItem()
        val brandCart = brandCart()
        remember(brandCart, rememberedItem)

        val visitFeaturedCartItems = produce(
            mapOf(brandCart to brandStats(brandCart, inStockItem(), rememberedItem)),
            retrievalParams = FetchAfterCartUpdateParams(setOf(), mapOf(), mapOf()),
        )

        assertThat(visitFeaturedCartItems.cartItemTokenByBrand).isEmpty()
    }

    private fun produce(
        brandStatsByBrandCart: Map<BrandCart, BrandStats>,
        retrievalParams: BrandCartRetrievalParams = BrandCartsByBrandTokensParams(setOf()),
    ): VisitFeaturedCartItems {
        return visitFeaturedCartItemsProducer.produces(
            brandCarts = brandStatsByBrandCart.keys.toList(),
            brandStatsByBrandToken = brandStatsByBrandCart.values.associateBy { it.brandToken },
            validatedGetCartRequest = mockk<ValidatedGetCartRequest> { every { this@mockk.retrievalParams } returns retrievalParams },
            sessionData = sessionData,
        )
    }

    private fun remember(brandCart: BrandCart, cartItem: CartItem) {
        visitFeaturedCartItemCache.set(sessionData, mapOf(brandCart.token!!.toToken<BRAND_CART>() to cartItem.token()))
    }

    private fun brandCart(): BrandCart = BrandCart(token = Token.generate<BRAND_CART>().id, brandToken = Token.generate<BRAND>().id)

    private fun brandStats(brandCart: BrandCart, vararg cartItems: CartItem): BrandStats {
        return BrandStatsFixture.create(
            brandToken = brandCart.brandToken(),
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = cartItems.toList(),
                itemPrices = itemPrices,
                minimumAmount = moneyOf(100_00L, USD),
                currency = USD,
            ),
        )
    }

    private fun inStockItem(): CartItem = CartItemFixture.create().withPrice()

    private fun preorderItem(): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        ).withPrice()
    }

    private fun CartItem.withPrice(): CartItem {
        itemPrices[token()] = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(50_00L, USD),
            discountedTotalItemPrice = moneyOf(50_00L, USD),
        )
        return this
    }

    private fun CartItem.token(): Token<CART_ITEM> = token!!.toToken()

    private fun BrandCart.brandToken(): Token<BRAND> = brandToken!!.toToken()
}
