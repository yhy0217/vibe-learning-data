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
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartApiReachedMinimumTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        // brand minimum is 200_00L
        brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L, reorderMinimumAmountCents = 100_00L)
        product = testSetupHelper.publishProduct(unitMultiplier = 1, brandToken = brand.token)
        // product option price is 10_00L
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `justReachedMinimum is true when updating the cart makes brand cart amount reach brand first order minimum`() {
        // retailer has not reached minimum
        var updateCartResponse = retailerUserTester.addToCart(product, productOption, 10)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isFalse()

        // retailer has reached minimum
        updateCartResponse = retailerUserTester.addToCart(product, productOption, 20)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isTrue()
    }

    @Test
    fun `justReachedMinimum is true when updating the cart makes brand cart amount reach brand reorder minimum`() {
        clock.advance(1, MINUTES) // Bust RetailerOrderedBrandsCache
        testSetupHelper.createBrandOrder(retailerUserTester.retailerToken, brand.token)
        testSetupHelper.updateRetailer(retailerUserTester.retailerToken) { event ->
            event.copy(lastOrderAt = clock.currentDateTime())
        }

        // retailer has not reached reorder minimum
        var updateCartResponse = retailerUserTester.addToCart(product, productOption, 5)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isFalse()

        // retailer has reached reorder minimum
        updateCartResponse = retailerUserTester.addToCart(product, productOption, 10)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isTrue()
    }

    @Test
    fun `justReachedMinimum is false if brand cart has already reached order minimum before the update`() {
        // retailer has reached minimum
        var updateCartResponse = retailerUserTester.addToCart(product, productOption, 20)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isTrue()

        // following updates that are above minimum should not flag justReachedMinimum
        updateCartResponse = retailerUserTester.addToCart(product, productOption, 50)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isFalse()

        // following updates that are below minimum should not flag justReachedMinimum
        updateCartResponse = retailerUserTester.addToCart(product, productOption, 10)
        assertThat(updateCartResponse.updatedBrandData.single { it.brandToken == brand.token.id }.justReachedMinimum)
            .isFalse()
    }

    @Test
    fun `justReachedMinimum is true when brand has no minimum and had no amount before`() {
        val noMinimumBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 0L, reorderMinimumAmountCents = 0L)
        val noMinimumProduct = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = noMinimumBrand.token)
        // product option price is 10_00L
        val noMinimumProductOption = testSetupHelper.createProductOption(productToken = noMinimumProduct.token)

        // retailer has reached minimum
        var updateCartResponse = retailerUserTester.addToCart(noMinimumProduct, noMinimumProductOption, 20)
        assertThat(
            updateCartResponse.updatedBrandData.single { it.brandToken == noMinimumBrand.token.id }.justReachedMinimum,
        ).isTrue()

        // following updates that are above minimum should not flag justReachedMinimum
        updateCartResponse = retailerUserTester.addToCart(noMinimumProduct, noMinimumProductOption, 50)
        assertThat(
            updateCartResponse.updatedBrandData.single { it.brandToken == noMinimumBrand.token.id }.justReachedMinimum,
        ).isFalse()
    }
}
