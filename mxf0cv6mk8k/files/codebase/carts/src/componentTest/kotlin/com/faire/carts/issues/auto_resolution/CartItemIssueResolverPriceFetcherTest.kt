package com.faire.carts.issues.auto_resolution

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.exceptions.CartServiceException.Type.PRICE_NOT_FOUND
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.proto.carts.CartV2
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemIssueResolverPriceFetcherTest {
    @MiskTestModule
    val module = object : InstallOnceModule() {
        override fun configure() {
            install(TestCartsAppModule())

            bind<CartItemPriceProvider>().toInstance(cartItemPriceProviderStub)
        }
    }

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartItemIssueResolverPriceFetcher: CartItemIssueResolverPriceFetcher

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: TestSetupProduct

    private val cartItemPriceProviderStub = mockk<CartItemPriceProvider>()
    private val defaultPrice = ProductOption.Price(
        wholesalePrice = moneyOf(20_00L, USD),
        retailPrice = moneyOf(40_00L, USD),
    )

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)

        every { cartItemPriceProviderStub.getPrice(any(), any()) } returns defaultPrice
        every { cartItemPriceProviderStub.getPrice(any(), any(), any(), any()) } returns defaultPrice
        every {
            cartItemPriceProviderStub.getPrices(any(), any(), any())
        } returns mapOf(Token.generate<CART_ITEM>() to defaultPrice)
        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } returns mapOf(Token.generate<PRODUCT_OPTION>() to defaultPrice)

        retailerUser.addToCart(product)
    }

    @Test
    fun `fetch price for item - can get price`() {
        val cartItem = retailerUser.getCart().getSingleCartItem()
        with(fetchPriceForItem(cartItem.token!!.toToken())!!) {
            assertThat(wholesalePrice).isEqualToUSD(20_00L)
            assertThat(retailPrice).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `fetch price for item - logs and returns null when cart has no retailer`() {
        verifyMissingRetailerHandling { cart ->
            assertThat(fetchPriceForItem(cart.getSingleCartItem().token!!.toToken())).isNull()
        }
    }

    @Test
    fun `fetch price for item - logs and returns null for cart service exceptions`() {
        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        every { cartItemPriceProviderStub.getPrice(any(), any()) } throws CartServiceException(
            type = PRICE_NOT_FOUND,
            debugMessage = "Price not found",
        )

        assertThat(fetchPriceForItem(cartItem.token!!.toToken())).isNull()

        assertThat(TestErrorAppender.takeLastMessageContaining("Price not found")).isNotNull()
    }

    @Test
    fun `fetch price for item - logs and returns null for missing wholesale price`() {
        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        every { cartItemPriceProviderStub.getPrice(any(), any()) } returns defaultPrice.copy(wholesalePrice = null)

        assertThat(fetchPriceForItem(cartItem.token!!.toToken())).isNull()

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Could not get wholesale price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for item - logs and returns null for missing retail price`() {
        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        every { cartItemPriceProviderStub.getPrice(any(), any()) } returns defaultPrice.copy(retailPrice = null)

        assertThat(fetchPriceForItem(cartItem.token!!.toToken())).isNull()
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Could not get retail price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for item - logs and returns null for zero wholesale price`() {
        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        every { cartItemPriceProviderStub.getPrice(any(), any()) } returns defaultPrice.copy(
            wholesalePrice = moneyOf(0L, USD),
        )

        assertThat(fetchPriceForItem(cartItem.token!!.toToken())).isNull()

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero wholesale price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for item - logs and returns null for zero retail price`() {
        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        every { cartItemPriceProviderStub.getPrice(any(), any()) } returns defaultPrice.copy(
            retailPrice = moneyOf(0L, USD),
        )

        assertThat(fetchPriceForItem(cartItem.token!!.toToken())).isNull()

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero retail price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for options - can get price`() {
        val cart = retailerUser.getCart()
        with(fetchPricesForOptions(cart.token!!.toToken()).values.single()) {
            assertThat(wholesalePrice).isEqualToUSD(20_00L)
            assertThat(retailPrice).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `fetch price for options - logs and returns empty when cart has no retailer`() {
        verifyMissingRetailerHandling { cart ->
            assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()
        }
    }

    @Test
    fun `fetch price for options - logs and returns empty for cart service exceptions`() {
        val cart = retailerUser.getCart()

        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } throws CartServiceException(type = PRICE_NOT_FOUND, debugMessage = "Price not found")

        assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()

        assertThat(TestErrorAppender.takeLastMessageContaining("Price not found")).isNotNull()
    }

    @Test
    fun `fetch price for options - logs and returns empty for missing wholesale price`() {
        val cart = retailerUser.getCart()

        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } returns mapOf(Token.generate<PRODUCT_OPTION>() to defaultPrice.copy(wholesalePrice = null))

        assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Could not get wholesale price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for options - logs and returns empty for missing retail price`() {
        val cart = retailerUser.getCart()

        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } returns mapOf(Token.generate<PRODUCT_OPTION>() to defaultPrice.copy(retailPrice = null))

        assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Could not get retail price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for options - logs and returns empty for zero wholesale price`() {
        val cart = retailerUser.getCart()

        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } returns mapOf(Token.generate<PRODUCT_OPTION>() to defaultPrice.copy(wholesalePrice = moneyOf(0L, USD)))

        assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero wholesale price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `fetch price for options - logs and returns empty for zero retail price`() {
        val cart = retailerUser.getCart()

        every {
            cartItemPriceProviderStub.getPrices(any<List<ProductOptionForPriceProvider>>(), any<Country>())
        } returns mapOf(Token.generate<PRODUCT_OPTION>() to defaultPrice.copy(retailPrice = moneyOf(0L, USD)))

        assertThat(fetchPricesForOptions(cart.token!!.toToken())).isEmpty()
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero retail price for cart item or product option"),
        ).isNotNull()
    }

    private fun fetchPriceForItem(cartItemToken: Token<CART_ITEM>): CartItemIssueResolverPriceFetcher.CartItemPrices? {
        return transactor.callPrimaryReadOnly { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)

            cartItemIssueResolverPriceFetcher.fetchOptionPrice(session, dbCartItem)
        }
    }

    private fun fetchPricesForOptions(
        cartToken: Token<CART>,
    ): Map<Token<PRODUCT_OPTION>, CartItemIssueResolverPriceFetcher.CartItemPrices> {
        return transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)

            cartItemIssueResolverPriceFetcher.fetchOptionPrices(session, dbCart, listOf())
        }
    }

    private fun verifyMissingRetailerHandling(test: (CartV2) -> Unit) {
        val cart = retailerUser.getCart()

        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, cart.token!!.toToken())
            dbCart.retailerToken = null
            session.update(dbCart)
        }

        test(cart)

        assertThat(TestErrorAppender.takeLastMessageContaining("Could not get retailer for cart ${cart.token}"))
            .isNotNull()
    }
}
