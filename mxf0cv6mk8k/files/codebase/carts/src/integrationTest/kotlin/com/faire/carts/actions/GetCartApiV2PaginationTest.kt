package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2PaginationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brandTokens: List<String>
    private lateinit var brands: List<BrandEvent>
    private lateinit var products: List<ProductEvent>
    private lateinit var productOptions: List<ProductOptionEvent>
    private lateinit var retailerSubUser: RetailerUserTester

    private val numberOfBrands = 10L

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brands = (1..numberOfBrands).map { testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L) }
        products = brands.map { testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = it.token) }
        productOptions = products.map { product ->
            val productOption = testSetupHelper.createProductOption(productToken = product.token)
            retailerUserTester.addToCart(product, productOption, 30L)
            clock.advance(1, TimeUnit.MINUTES)
            productOption
        }
        // sorted by descending order of last updated time
        brandTokens = brands.reversed().map { it.token.id }
        retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
    }

    @Test
    fun `pagination with an empty cart`() {
        val emptyCartRetailer = retailerUserTesterFactory.create()
        val getCartResponse = emptyCartRetailer.getCart(
            cartToken = emptyCartRetailer.cartToken,
            maxResults = 5,
            savedForLater = false,
        )
        with(getCartResponse) {
            assertThat(brandCarts).isEmpty()
            assertThat(cursor).isNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(0)
        }
    }

    @Test
    fun `pagination with max results not multiple of total brand carts`() {
        val maxResults = 6
        var getCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = false,
        )
        with(getCartResponse) {
            assertThat(brandCarts).hasSize(maxResults)
            assertThat(brandCarts.map { it.brandToken }).containsExactlyElementsOf(brandTokens.subList(0, maxResults))
            assertThat(cursor).isNotNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(numberOfBrands)
        }
        getCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            cursor = getCartResponse.cursor,
            savedForLater = false,
        )
        with(getCartResponse) {
            assertThat(brandCarts).hasSize(numberOfBrands.toInt() - maxResults)
            assertThat(brandCarts.map { it.brandToken })
                .containsExactlyElementsOf(brandTokens.subList(maxResults, numberOfBrands.toInt()))
            assertThat(cursor).isNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(numberOfBrands)
        }

        getCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = true,
        )
        with(getCartResponse) {
            assertThat(cartStats!!.activeBrandCount).isEqualTo(numberOfBrands)
            assertThat(cartStats!!.savedForLaterBrandCount).isEqualTo(0)
        }
    }

    @Test
    fun `pagination with max results multiple of total brand carts`() {
        val maxResults = 10

        val getCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = false,
        )
        with(getCartResponse) {
            assertThat(brandCarts).hasSize(maxResults)
            assertThat(brandCarts.map { it.brandToken }).containsExactlyElementsOf(brandTokens)
            assertThat(cursor).isNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(numberOfBrands)
        }
    }

    @Test
    fun `pagination with empty brand carts`() {
        val maxResults = numberOfBrands.toInt()

        // empty a brand cart
        retailerUserTester.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brands[0].token.id,
                        items = listOf(
                            CartItemForUpdate(
                                productOptionToken = productOptions[0].token.id,
                                quantity = 0L,
                                brandToken = brands[0].token.id,
                            ),
                        ),
                    ),
                ),
            ),
        )

        val getCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = false,
        )

        with(getCartResponse) {
            assertThat(brandCarts).hasSize(maxResults - 1)
            assertThat(cursor).isNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(numberOfBrands - 1)
        }
    }

    @Test
    fun `pagination with saved for later`() {
        val maxResults = 5
        val savedForLaterBrandCount = 3
        val activeBrandCount = numberOfBrands - savedForLaterBrandCount
        for (index in 0..(savedForLaterBrandCount - 1).toInt()) {
            retailerUserTester.updateCart(
                request = UpdateCartRequestV2(
                    items = listOf(
                        CartItemForUpdate(
                            brandToken = brands[index].token.id,
                            productOptionToken = productOptions[index].token.id,
                            quantity = 30L,
                            savedForLater = true,
                        ),
                    ),
                ),
            )
        }

        val getActiveCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = false,
        )

        with(getActiveCartResponse) {
            assertThat(brandCarts).hasSize(maxResults)
            assertThat(cursor).isNotNull()
            assertThat(cartStats!!.activeBrandCount).isEqualTo(activeBrandCount)
        }

        val getSavedForLaterCartResponse = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = maxResults,
            savedForLater = true,
        )

        with(getSavedForLaterCartResponse) {
            assertThat(brandCarts).hasSize(savedForLaterBrandCount)
            assertThat(cursor).isNull()
            assertThat(cartStats!!.savedForLaterBrandCount).isEqualTo(savedForLaterBrandCount.toLong())
        }
    }

    @Test
    fun `pagination with query filter for product name`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUserTester.addToCart(product, productOption, 30)

        val getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "candle",
        )

        with(getCartResponseFilteredByQuery.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
        }
    }

    @Test
    fun `pagination with query filter with multiple products match for the same brand cart`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val products = (1..6).map {
            testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle $it")
        }
        for (product in products) {
            val productOption = testSetupHelper.createProductOption(productToken = product.token)
            retailerUserTester.addToCart(product, productOption, 30)
        }

        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)

        val products2 = (1..6).map {
            testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token, name = "Red Candle $it")
        }
        for (product in products2) {
            val productOption = testSetupHelper.createProductOption(productToken = product.token)
            retailerUserTester.addToCart(product, productOption, 30)
        }

        val getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "candle",
        )

        // we return 2 brand carts
        assertThat(getCartResponseFilteredByQuery.cartStats!!.activeBrandCount).isEqualTo(2)
        assertThat(getCartResponseFilteredByQuery.brandCarts).hasSize(2)

        with(getCartResponseFilteredByQuery.brandCarts.single { it.brandToken == brand.token.id }) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        }

        with(getCartResponseFilteredByQuery.brandCarts.single { it.brandToken == brand2.token.id }) {
            assertThat(brandToken).isEqualTo(brand2.token.id)
            assertThat(cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(products2.map { it.token.id })
        }
    }

    @Test
    fun `pagination with query filter for brand name`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L, name = "Best Candles Co.")
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L, name = "Light Bulb")

        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token)
        val product2Option = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUserTester.addToCart(product, productOption, 30)
        retailerUserTester.addToCart(product2, product2Option, 30)

        val getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "candle",
        )

        with(getCartResponseFilteredByQuery.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
        }
    }

    @Test
    fun `pagination with query filter for product option brand code`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)

        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token, brandCode = "SKU-11223344")

        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token)
        val product2Option = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUserTester.addToCart(product, productOption, 30)
        retailerUserTester.addToCart(product2, product2Option, 30)

        val getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "1122",
        )

        with(getCartResponseFilteredByQuery.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
        }
    }

    @Test
    fun `pagination with query filter for product option gtin`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)

        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token, gtin = "12345670")

        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token)
        val product2Option1 = testSetupHelper.createProductOption(productToken = product2.token)
        val product2Option2 = testSetupHelper.createProductOption(productToken = product2.token, gtin = "00614141004447")

        retailerUserTester.addToCart(product, productOption, 30)
        retailerUserTester.addToCart(product2, product2Option1, 30)
        retailerUserTester.addToCart(product2, product2Option2, 30)

        var getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "12345670",
        )
        with(getCartResponseFilteredByQuery.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
        }

        getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "00614141004447",
        )
        with(getCartResponseFilteredByQuery.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand2.token.id)
            assertThat(cartItems.values.map { it.productOptionToken }).containsExactlyInAnyOrder(product2Option1.token.id, product2Option2.token.id)
        }

        // partial match does not count
        getCartResponseFilteredByQuery = retailerUserTester.getCart(
            cartToken = retailerUserTester.cartToken,
            maxResults = 5,
            savedForLater = false,
            query = "12345",
        )
        assertThat(getCartResponseFilteredByQuery.brandCarts).isEmpty()
    }
}
