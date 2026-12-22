package com.faire.carts.filter_sections.aggregations

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SubmittedForReviewAggregatorTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var submittedForReviewAggregator: SubmittedForReviewAggregator

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var retailerSubUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User",
        )

        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerSubUser.addToCart(product, productOption, 10)
    }

    @Test
    fun `hasBrandCartsSubmittedForCheckout is false for empty cart`() {
        val emptyCartUserTester = retailerUserTesterFactory.create()

        val result = submittedForReviewAggregator.computeAggregations(
            retailerToken = emptyCartUserTester.retailerToken,
            cartToken = emptyCartUserTester.cartToken,
        )

        assertThat(result.hasBrandCartsSubmittedForCheckout).isFalse()
    }

    @Test
    fun `hasBrandCartsSubmittedForCheckout is false when no brand carts submitted for review`() {
        val result = submittedForReviewAggregator.computeAggregations(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
        )

        assertThat(result.hasBrandCartsSubmittedForCheckout).isFalse()
    }

    @Test
    fun `hasBrandCartsSubmittedForCheckout is true when brand carts submitted for review exist`() {
        // Sub user submits the brand cart for review
        retailerSubUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerUserTester.accountUserToken.id),
                brandTokens = listOf(brand.token.id),
            ),
        )

        val result = retailerUserTester.inSession {
            submittedForReviewAggregator.computeAggregations(
                retailerToken = retailerUserTester.retailerToken,
                cartToken = retailerUserTester.cartToken,
            )
        }

        assertThat(result.hasBrandCartsSubmittedForCheckout).isTrue()
    }
}

private val AggregationResult.hasBrandCartsSubmittedForCheckout: Boolean
    get() {
        val optionKey = CartFilters.buildOptionKey(CartFilters.SUBMITTED_FOR_REVIEW_KEY_PREFIX, CartFilters.SUBMITTED_FOR_REVIEW_VALUE)
        return resultCountsByOptionKey.getValue(optionKey) == 1L
    }
