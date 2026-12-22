package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.applyIfNotNull
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class InternalGetUnlistedProductsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var unlistedProductsUserTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    private lateinit var brandUser: UnlistedProductsUserTester
    private lateinit var retailerUser: UnlistedProductsUserTester
    private lateinit var cartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        cartToken = testHelper.cartToken
        brandToken = testHelper.brandToken
        retailerUser = unlistedProductsUserTesterFactory.createRetailer()
        brandUser = unlistedProductsUserTesterFactory.createBrand(brandToken)
        testHelper.createCart(retailerUser.getRetailerToken(), cartToken)
    }

    @Test
    fun `gets unlisted products by cart_token`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // Create unlisted products for another brand
        val anotherBrandToken = testHelper.createBrandToken()
        val unlistedProductsForAnotherBrand = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = unlistedProductsForAnotherBrand,
        )

        // Create unlisted products in another cart
        val anotherCartToken = "c_some_other_cart_token".toToken<CART>()
        testHelper.createCart(retailerUser.getRetailerToken(), anotherCartToken)
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = anotherCartToken,
            brandToken = brandToken,
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = anotherCartToken,
                brandToken = brandToken,
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Gets unlisted products for both brands but not for another cart
        verifyGetUnlistedProductsResponse(
            actualGetResponse = retailerUser.internalGetUnlistedProducts(cartToken = cartToken),
            expectedUnlistedProducts = unlistedProducts + unlistedProductsForAnotherBrand,
            state = UnlistedProduct.State.CREATED,
        )
    }

    @Test
    fun `get by cart_token should only get created unlisted products`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // Delete one of the created unlisted products
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = createResponse.unlistedProducts.drop(1),
        )

        verifyGetUnlistedProductsResponse(
            actualGetResponse = retailerUser.internalGetUnlistedProducts(cartToken = cartToken),
            expectedUnlistedProducts = createResponse.unlistedProducts.drop(1),
            state = UnlistedProduct.State.CREATED,
        )

        // Move to ORDERED state
        retailerUser.orderUnlistedProducts(unlistedProducts)

        assertThat(retailerUser.internalGetUnlistedProducts(cartToken = cartToken).unlistedProductsByBrandToken).isEmpty()
    }

    @Test
    fun `gets unlisted products by brand_order_token`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // Create unlisted products for another brand order
        val anotherBrandToken = testHelper.createBrandToken()
        val anotherUnlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = anotherUnlistedProducts,
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(unlistedProducts)
        retailerUser.orderUnlistedProducts(anotherUnlistedProducts)

        verifyGetUnlistedProductsResponse(
            actualGetResponse = retailerUser.internalGetUnlistedProducts(brandOrderToken = brandOrder.token),
            expectedUnlistedProducts = unlistedProducts,
            state = UnlistedProduct.State.ORDERED,
        )
    }

    @Test
    fun `get by retailer and brand_order_token should get ORDERED and not DELETED unlisted products`() {
        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 3,
                cartToken = cartToken,
                brandToken = brandToken,
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Delete one of the created unlisted products
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = createResponse.unlistedProducts.drop(1),
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(createResponse.unlistedProducts)

        // reject the last one
        brandUser.rejectUnlistedProducts(
            unlistedProducts = listOf(createResponse.unlistedProducts.last()),
        )

        // only the ordered unlisted products should be returned
        verifyGetUnlistedProductsResponse(
            actualGetResponse = retailerUser.internalGetUnlistedProducts(brandOrderToken = brandOrder.token),
            expectedUnlistedProducts = createResponse.unlistedProducts.drop(1).dropLast(1),
            state = UnlistedProduct.State.ORDERED,
        )
    }

    @Test
    fun `get by brand and brand_order_token should not get DELETED unlisted products`() {
        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 3,
                cartToken = cartToken,
                brandToken = brandToken,
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Delete one of the created unlisted products
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = createResponse.unlistedProducts.drop(1),
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(createResponse.unlistedProducts)

        // reject the last one
        brandUser.rejectUnlistedProducts(
            unlistedProducts = listOf(createResponse.unlistedProducts.last()),
        )

        // the ordered and rejected unlisted products should be returned
        verifyGetUnlistedProductsResponse(
            actualGetResponse = brandUser.internalGetUnlistedProducts(brandOrderToken = brandOrder.token),
            expectedUnlistedProducts = createResponse.unlistedProducts.drop(1),
        )
    }

    @Test
    fun `only cart_token or brand_order_token needs to be provided`() {
        assertThatThrownBy {
            retailerUser.internalGetUnlistedProducts(
                cartToken = null,
                brandOrderToken = null,
            )
        }.isBadRequest()

        assertThatThrownBy {
            retailerUser.internalGetUnlistedProducts(
                cartToken = cartToken,
                brandOrderToken = testHelper.brandOrderToken,
            )
        }.isBadRequest()
    }

    private fun verifyGetUnlistedProductsResponse(
        actualGetResponse: GetUnlistedProductsResponse,
        expectedUnlistedProducts: List<UnlistedProduct>,
        state: UnlistedProduct.State? = null,
    ) {
        val actualGetResults = actualGetResponse
            .unlistedProductsByBrandToken
            .mapValues { it.value.unlistedProducts }
        val expectedGetResults = expectedUnlistedProducts
            .groupBy { it.brandToken!! }
        assertThat(actualGetResults.keys).containsExactlyInAnyOrderElementsOf(expectedGetResults.keys)
        for (brandToken in actualGetResults.keys) {
            assertThat(actualGetResults.getValue(brandToken))
                .usingRecursiveFieldByFieldElementComparatorOnFields(*testHelper.fieldsToCompareForCreate.toTypedArray())
                .containsExactlyInAnyOrderElementsOf(expectedGetResults.getValue(brandToken))
                .applyIfNotNull(state) { allMatch { it.state == state } }
        }
    }
}
