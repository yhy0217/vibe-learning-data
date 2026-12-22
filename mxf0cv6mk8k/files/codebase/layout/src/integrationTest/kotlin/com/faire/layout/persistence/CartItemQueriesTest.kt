package com.faire.layout.persistence

import com.faire.carts.CartItemEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var clock: TestClock

    private lateinit var cartToken: Token<CART>
    private lateinit var otherCartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var otherBrandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        cartToken = Token.generate()
        otherCartToken = Token.generate()
        brandToken = Token.generate()
        otherBrandToken = Token.generate()
        retailerToken = Token.generate()
    }

    private fun createCartItem(
        cart: Token<CART> = cartToken,
        brand: Token<BRAND> = brandToken,
        product: Token<PRODUCT> = Token.generate(),
        productOption: Token<PRODUCT_OPTION> = Token.generate(),
        quantity: Long = 1L,
        savedForLater: Boolean = false,
        price: FaireMoney = moneyOf(0L, USD),
        testerPrice: FaireMoney = moneyOf(0L, USD),
        includesTester: Boolean = false,
        prepackToken: Token<PREPACK>? = null,
    ): CartItemEvent = testSetupHelper.createCartItemEvent(
        cartToken = cart,
        brandToken = brand,
        retailerToken = retailerToken,
        productToken = product,
        productOptionToken = productOption,
        quantity = quantity,
        price = price,
        testerPrice = testerPrice,
        includesTester = includesTester,
        savedForLater = savedForLater,
        productCollectionToken = prepackToken,
    )

    private fun query(): List<CartItemPromoDetail> =
        transactor.callReplicaReadOnly { session ->
            CartItemQueries.cartItemPromoDetailsForBrand(session, cartToken, brandToken)
        }

    private fun queryProductTokensInCart(): List<Token<PRODUCT>> =
        transactor.callReplicaReadOnly { session ->
            CartItemQueries.productTokensInCartMostRecentFirst(session, cartToken, brandToken)
        }

    private fun queryQuantityByProductOptionToken(product: Token<PRODUCT>): Map<Token<PRODUCT_OPTION>, Long> =
        transactor.callReplicaReadOnly { session ->
            CartItemQueries.quantityByProductOptionToken(session, cartToken, product)
        }

    @Test
    fun `findPublishedItemsByPrepackTokens retains missing options but excludes deleted options and inactive members`() {
        testSetupHelper.createBrand(token = brandToken)
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val liveOption = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            state = Product.State.SALES_PAUSED,
        )
        val deletedOption = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )
        val zeroQuantityOption = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)
        val missingOptionToken = Token.generate<PRODUCT_OPTION>()
        val published = testSetupHelper.createPrepackForProductOptions(
            product,
            listOf(
                liveOption.token to 2L,
                deletedOption.token to 1L,
                zeroQuantityOption.token to 0L,
                missingOptionToken to 1L,
            ),
        )
        val draft = testSetupHelper.createPrepackForProductOptions(product, listOf(liveOption.token to 2L))
        val archived = testSetupHelper.createPrepackForProductOptions(product, listOf(liveOption.token to 2L))
        testSetupHelper.updatePrepack(draft) { it.copy(state = ProductCollection.State.DRAFT) }
        testSetupHelper.updatePrepack(archived) { it.copy(state = ProductCollection.State.ARCHIVED) }

        val result = transactor.callReplicaReadOnly { session ->
            CartItemQueries.findPublishedItemsByPrepackTokens(session, setOf(published.token, draft.token, archived.token))
        }

        assertThat(result.keys).containsExactly(published.token)
        assertThat(result.getValue(published.token)).containsExactlyInAnyOrder(
            CartPromoPrepackItem(
                prepackToken = published.token,
                productToken = product.token,
                productOptionToken = liveOption.token,
                quantityPerPack = 2L,
                saleState = Product.State.SALES_PAUSED,
            ),
            CartPromoPrepackItem(
                prepackToken = published.token,
                productToken = product.token,
                productOptionToken = missingOptionToken,
                quantityPerPack = 1L,
                saleState = null,
            ),
        )
    }

    @Test
    fun `cartItemPromoDetailsForBrand projects the display type on every row of a display prepack`() {
        testSetupHelper.createBrand(token = brandToken)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            merchandisingType = Product.MerchandisingType.DISPLAY,
        )
        val prepackToken = Token.generate<PREPACK>()
        val existingOption = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)
        createCartItem(product = product.token, productOption = existingOption.token, prepackToken = prepackToken)
        createCartItem(product = product.token, prepackToken = prepackToken)

        assertThat(query().map { it.prepackToken to it.merchandisingType }).containsExactly(
            prepackToken to Product.MerchandisingType.DISPLAY,
            prepackToken to Product.MerchandisingType.DISPLAY,
        )
    }

    @Test
    fun `cartItemPromoDetailsForBrand returns per-item detail for the cart and brand`() {
        val prepackToken = Token.generate<PREPACK>()
        val item1 = createCartItem(quantity = 2L, prepackToken = prepackToken)
        val item2 = createCartItem(quantity = 3L)

        assertThat(query()).containsExactlyInAnyOrder(
            CartItemPromoDetail(
                cartItemToken = item1.token,
                productToken = item1.productToken,
                productOptionToken = item1.productOptionToken,
                quantity = item1.quantity,
                priceCents = 0L,
                currency = USD,
                testerPriceCents = 0L,
                testerPriceCurrency = USD,
                includesTester = false,
                prepackToken = prepackToken,
            ),
            CartItemPromoDetail(
                cartItemToken = item2.token,
                productToken = item2.productToken,
                productOptionToken = item2.productOptionToken,
                quantity = item2.quantity,
                priceCents = 0L,
                currency = USD,
                testerPriceCents = 0L,
                testerPriceCurrency = USD,
                includesTester = false,
            ),
        )
    }

    @Test
    fun `cartItemPromoDetailsForBrand projects replicated price fields`() {
        val item = createCartItem(
            quantity = 2L,
            price = moneyOf(1_250L, USD),
            testerPrice = moneyOf(300L, USD),
            includesTester = true,
        )

        assertThat(query()).containsExactly(
            CartItemPromoDetail(
                cartItemToken = item.token,
                productToken = item.productToken,
                productOptionToken = item.productOptionToken,
                quantity = 2L,
                priceCents = 1_250L,
                currency = USD,
                testerPriceCents = 300L,
                testerPriceCurrency = USD,
                includesTester = true,
            ),
        )
    }

    @Test
    fun `cartItemPromoDetailsForBrand projects non-USD currency from the replication event`() {
        createCartItem(price = moneyOf(900L, EUR), testerPrice = moneyOf(0L, EUR))

        assertThat(query().single().currency).isEqualTo(EUR)
    }

    @Test
    fun `cartItemPromoDetailsForBrand projects tester price currency independently of item currency`() {
        createCartItem(
            price = moneyOf(900L, EUR),
            testerPrice = moneyOf(250L, USD),
            includesTester = true,
        )

        val detail = query().single()
        assertThat(detail.currency).isEqualTo(EUR)
        assertThat(detail.testerPriceCurrency).isEqualTo(USD)
    }

    @Test
    fun `cartItemPromoDetailsForBrand filters by brand`() {
        val item = createCartItem()
        createCartItem(brand = otherBrandToken)

        assertThat(query().map { it.cartItemToken }).containsExactly(item.token)
    }

    @Test
    fun `cartItemPromoDetailsForBrand filters by cart`() {
        val item = createCartItem()
        createCartItem(cart = otherCartToken)

        assertThat(query().map { it.cartItemToken }).containsExactly(item.token)
    }

    @Test
    fun `cartItemPromoDetailsForBrand excludes items with non-positive quantity`() {
        val item = createCartItem(quantity = 1L)
        createCartItem(quantity = 0L)

        assertThat(query().map { it.cartItemToken }).containsExactly(item.token)
    }

    @Test
    fun `cartItemPromoDetailsForBrand excludes saved-for-later items`() {
        val item = createCartItem(savedForLater = false)
        createCartItem(savedForLater = true)

        assertThat(query().map { it.cartItemToken }).containsExactly(item.token)
    }

    @Test
    fun `cartItemPromoDetailsForBrand returns empty when no matching items`() {
        assertThat(query()).isEmpty()
    }

    @Test
    fun `productTokensInCartMostRecentFirst excludes items with non-positive quantity`() {
        val item = createCartItem(quantity = 1L)
        createCartItem(quantity = 0L)

        assertThat(queryProductTokensInCart()).containsExactly(item.productToken)
    }

    @Test
    fun `productTokensInCartMostRecentFirst filters by cart`() {
        val item = createCartItem()
        createCartItem(cart = otherCartToken)

        assertThat(queryProductTokensInCart()).containsExactly(item.productToken)
    }

    @Test
    fun `productTokensInCartMostRecentFirst filters by brand`() {
        val item = createCartItem()
        createCartItem(brand = otherBrandToken)

        assertThat(queryProductTokensInCart()).containsExactly(item.productToken)
    }

    @Test
    fun `productTokensInCartMostRecentFirst includes saved-for-later items`() {
        val item = createCartItem(savedForLater = false)
        val savedForLaterItem = createCartItem(savedForLater = true)

        assertThat(queryProductTokensInCart())
            .containsExactlyInAnyOrder(item.productToken, savedForLaterItem.productToken)
    }

    @Test
    fun `productTokensInCartMostRecentFirst returns the most recently added product first`() {
        val oldest = createCartItem()
        clock.advance(1, MINUTES)
        val middle = createCartItem()
        clock.advance(1, MINUTES)
        val newest = createCartItem()

        assertThat(queryProductTokensInCart())
            .containsExactly(newest.productToken, middle.productToken, oldest.productToken)
    }

    @Test
    fun `productTokensInCartMostRecentFirst returns a product once, at its most recent position`() {
        val product = Token.generate<PRODUCT>()
        createCartItem(product = product)
        clock.advance(1, MINUTES)
        val other = createCartItem()
        clock.advance(1, MINUTES)
        createCartItem(product = product)

        assertThat(queryProductTokensInCart()).containsExactly(product, other.productToken)
    }

    @Test
    fun `quantityByProductOptionToken sums the product's options in the cart`() {
        val product = Token.generate<PRODUCT>()
        val small = Token.generate<PRODUCT_OPTION>()
        val large = Token.generate<PRODUCT_OPTION>()
        createCartItem(product = product, productOption = small, quantity = 2L)
        createCartItem(product = product, productOption = small, quantity = 1L)
        createCartItem(product = product, productOption = large, quantity = 4L)

        assertThat(queryQuantityByProductOptionToken(product)).containsOnly(entry(small, 3L), entry(large, 4L))
    }

    @Test
    fun `quantityByProductOptionToken leaves out other products, other carts, saved-for-later and zero quantities`() {
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        createCartItem(product = product, productOption = option, quantity = 2L)
        createCartItem(productOption = option, quantity = 5L)
        createCartItem(cart = otherCartToken, product = product, productOption = option, quantity = 5L)
        createCartItem(product = product, productOption = option, quantity = 5L, savedForLater = true)
        createCartItem(product = product, quantity = 0L)

        assertThat(queryQuantityByProductOptionToken(product)).containsOnly(entry(option, 2L))
    }
}
