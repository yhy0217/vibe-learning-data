package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandCartsActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        this.retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `maxResults cannot be null or less than 0`() {
        assertThatThrownBy { retailerUser.getBrandCarts(maxResults = null) }
            .isBadRequest("maxResults must be greater than 0")

        assertThatThrownBy { retailerUser.getBrandCarts(maxResults = -1) }
            .isBadRequest("maxResults must be greater than 0")
    }

    @Test
    fun `returns empty response`() {
        assertThat(retailerUser.getBrandCarts().brandCarts).isEmpty()
    }

    @Test
    fun `returns brand cart`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 30L)

        assertThat(retailerUser.getBrandCarts().brandCarts.single().brandToken).isEqualTo(brand.token.id)
    }

    @Test
    fun `returns retailer's own cart`() {
        val otherRetailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 30L)

        with(retailerUser.getBrandCarts()) {
            assertThat(cartToken).isEqualTo(retailerUser.cartToken.id)
            assertThat(brandCarts.single().brandToken).isEqualTo(brand.token.id)
        }

        with(otherRetailerUser.getBrandCarts()) {
            assertThat(cartToken).isEqualTo(otherRetailerUser.cartToken.id)
            assertThat(cartToken).isNotEqualTo(retailerUser.cartToken.id)
            assertThat(brandCarts).isEmpty()
        }
    }

    @Test
    fun `does not filter on saved for later`() {
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product1 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product1, productOption1, 30L)
        retailerUser.addToCart(product2, productOption2, 30L)

        // Move brand1 to save for later
        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = productOption1.token.id,
                                quantity = 30L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )
        assertThat(retailerUser.getCart(savedForLater = true).brandCarts.single().brandToken).isEqualTo(brand1.token.id)

        // listing brand carts returns both saved for later and non-saved for later brand carts
        assertThat(retailerUser.getBrandCarts().brandCarts)
            .extracting<String> { it.brandToken!! }
            .containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
    }

    @Test
    // no run jobs means no details are automatically persisted
    fun `does not record discrepancy metrics when dark read comparison setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211, false)

        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 30L)
        retailerUser.getBrandCarts()

        assertThatMetric(BrandCartDetailsDarkReadComparisonMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    // no run jobs means no details are automatically persisted
    fun `records discrepancy metrics when dark read comparison setting is enabled`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 30L)
        retailerUser.getBrandCarts()

        assertThatMetric(BrandCartDetailsDarkReadComparisonMetric)
            .withAnyLabels()
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `returns ACTIVE brand carts before SAVED_FOR_LATER`() {
        val activeBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val activeProduct = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = activeBrand.token)
        val activeProductOption = testSetupHelper.createProductOption(productToken = activeProduct.token)

        val savedForLaterBrand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val savedForLaterProduct1 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = savedForLaterBrand1.token)
        val savedForLaterProductOption1 = testSetupHelper.createProductOption(productToken = savedForLaterProduct1.token)

        val savedForLaterBrand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val savedForLaterProduct2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = savedForLaterBrand2.token)
        val savedForLaterProductOption2 = testSetupHelper.createProductOption(productToken = savedForLaterProduct2.token)

        // Add savedForLaterBrand1 first
        retailerUser.addToCart(savedForLaterProduct1, savedForLaterProductOption1, 30L)
        clock.advance(1, TimeUnit.SECONDS)
        // Add savedForLaterBrand2 second
        retailerUser.addToCart(savedForLaterProduct2, savedForLaterProductOption2, 30L)
        clock.advance(1, TimeUnit.SECONDS)
        // Add activeBrand third
        retailerUser.addToCart(activeProduct, activeProductOption, 30L)
        clock.advance(1, TimeUnit.SECONDS)

        // Move both savedForLaterBrands to save for later
        retailerUser.updateBrandCartSavedForLater(savedForLaterBrand1.token)
        clock.advance(1, TimeUnit.SECONDS)
        retailerUser.updateBrandCartSavedForLater(savedForLaterBrand2.token)

        // ACTIVE should come before SAVED_FOR_LATER regardless of lastUpdatedByRetailerAt
        // Order: activeBrand (ACTIVE), savedForLaterBrand2 (SFL, most recent), savedForLaterBrand1 (SFL, older)

        val firstPageResponse = retailerUser.getBrandCarts(maxResults = 2)
        assertThat(firstPageResponse.brandCarts).hasSize(2)
        assertThat(firstPageResponse.brandCarts[0].brandToken).isEqualTo(activeBrand.token.id)
        assertThat(firstPageResponse.brandCarts[1].brandToken).isEqualTo(savedForLaterBrand2.token.id)
        assertThat(firstPageResponse.cursor).isNotNull()

        // Second page using cursor
        val secondPageResponse = retailerUser.getBrandCarts(maxResults = 2, cursor = firstPageResponse.cursor)
        assertThat(secondPageResponse.brandCarts).hasSize(1)
        assertThat(secondPageResponse.brandCarts[0].brandToken).isEqualTo(savedForLaterBrand1.token.id)
        assertThat(secondPageResponse.cursor).isNull()
    }
}
