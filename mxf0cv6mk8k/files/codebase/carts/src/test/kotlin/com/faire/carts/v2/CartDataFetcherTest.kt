package com.faire.carts.v2

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.AugmentedCartItemsProducer
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.BrandCartsProducer
import com.faire.carts.producers.CartDataFetcherGraph
import com.faire.carts.producers.CartProductLeadTimeOverridesProducer
import com.faire.carts.producers.ProductBrandPromoProducer
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartDataFetcherTest {
    private val cartDataFetcherDataLoader = mockk<CartDataFetcherDataLoader>()
    private val brandPromoProductDataProducer = mockk<BrandPromoProductDataProducer>()
    private val productBrandPromoProducer = mockk<ProductBrandPromoProducer>()
    private val brandProductPromoPriceCalculatorProducer = mockk<BrandProductPromoPriceCalculatorProducer>()
    private val augmentedCartItemsProducer = mockk<AugmentedCartItemsProducer>()
    private val cartProductLeadTimeOverridesProducer = mockk<CartProductLeadTimeOverridesProducer>()
    private val brandCartsProducer = mockk<BrandCartsProducer>()
    private val settings = mockk<Settings>()
    private val cartDataFetcherGraph = mockk<CartDataFetcherGraph>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val cartDataFetcher = CartDataFetcher(
        cartDataFetcherDataLoader = cartDataFetcherDataLoader,
        brandPromoProductDataProducer = brandPromoProductDataProducer,
        productBrandPromoProducer = productBrandPromoProducer,
        brandProductPromoPriceCalculatorProducer = brandProductPromoPriceCalculatorProducer,
        augmentedCartItemsProducer = augmentedCartItemsProducer,
        cartProductLeadTimeOverridesProducer = cartProductLeadTimeOverridesProducer,
        brandCartsProducer = brandCartsProducer,
        settings = settings,
        cartDataFetcherGraph = cartDataFetcherGraph,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )
    private val augmentedLines = mutableListOf<CartItemWithoutProductFields>()

    private val product = CartProductForCartRetrievalFixture.create()
    private val productOption = CartProductOptionForCartRetrievalFixture.create()
    private val loadedLine = CartItemWithoutProductFieldsFixture.create(
        productToken = product.token,
        productOptionToken = productOption.token,
    )
    private val lineMissingOption = CartItemWithoutProductFieldsFixture.create(
        productToken = product.token,
        productOptionToken = Token.generate(),
    )

    @BeforeEach
    fun setup() {
        every { settings.get(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102) } returns false
        every { cartDataFetcherDataLoader.getCartData(any(), any()) } returns cartData(listOf(loadedLine, lineMissingOption))
        every { brandPromoProductDataProducer.produces(any()) } returns setOf()
        every { productBrandPromoProducer.produce(any(), any()) } returns listOf()
        every { brandProductPromoPriceCalculatorProducer.produce(any()) } returns null
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Token<RETAILER>>()) } returns false
        every { cartProductLeadTimeOverridesProducer.produces(any()) } returns mapOf()
        every {
            augmentedCartItemsProducer.produces(
                autoResolvedCartItemsWithoutProductFields = any(),
                cartProducts = any(),
                cartProductLeadTimes = any(),
                cartProductOptions = any(),
                cartBrands = any(),
                requestedShipDates = any(),
                cartRetailer = any(),
                productPromoPriceCalculator = any(),
                isFaireSourceEligibleRetailer = any(),
            )
        } answers {
            val lines = firstArg<AutoResolvedCartItemsWithoutProductFields>().cartItemsWithoutProductFields
            augmentedLines += lines
            lines.map { it.cartItem!! }
        }
        every { brandCartsProducer.produce(any(), any(), any()) } returns listOf()
    }

    @Test
    fun `lines missing product data are left out of the augmented lines and returned when the option is on`() {
        val cartData = getCartData(skipItemsMissingProductData = true)

        assertThat(augmentedLines).containsExactly(loadedLine)
        assertThat(cartData.cartItems).containsExactly(loadedLine.cartItem)
        assertThat(cartData.itemsMissingProductData).containsExactly(lineMissingOption.cartItem)
    }

    @Test
    fun `every line is augmented when the option is off`() {
        val cartData = getCartData(skipItemsMissingProductData = false)

        assertThat(augmentedLines).containsExactly(loadedLine, lineMissingOption)
        assertThat(cartData.itemsMissingProductData).isEmpty()
    }

    private fun getCartData(skipItemsMissingProductData: Boolean): CartDataWithCartProduct = cartDataFetcher.getCartData(
        retailer = CartRetailerFixture.create(),
        validatedGetCartRequest = mockk<ValidatedGetCartRequest>(),
        skipItemsMissingProductData = skipItemsMissingProductData,
    )

    private fun cartData(lines: List<CartItemWithoutProductFields>): CartData = CartData(
        requestedShipDates = mapOf(),
        cartItemsWithoutProductFields = lines,
        paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = listOf()),
        brands = mapOf(),
        products = mapOf(product.token to product),
        productOptions = mapOf(productOption.token to productOption),
        cartItemIssues = mapOf(),
        cartStats = null,
    )
}
