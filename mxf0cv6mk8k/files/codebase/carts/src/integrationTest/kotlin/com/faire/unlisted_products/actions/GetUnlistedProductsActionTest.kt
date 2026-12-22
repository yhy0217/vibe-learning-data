package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.api.isGrpcException
import com.faire.api.isStatus
import com.faire.api.isUnauthorized
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetUnlistedProductsRequest
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.applyIfNotNull
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class GetUnlistedProductsActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var unlistedProductsUserTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    private lateinit var brandUser: UnlistedProductsUserTester
    private lateinit var retailerUser: UnlistedProductsUserTester
    private lateinit var cartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandOrderToken: Token<BRAND_ORDER>

    @BeforeEach
    fun setup() {
        cartToken = testHelper.cartToken
        brandToken = testHelper.brandToken
        brandOrderToken = testHelper.brandOrderToken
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
            actualGetResponse = retailerUser.getUnlistedProducts(cartToken = cartToken),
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
            actualGetResponse = retailerUser.getUnlistedProducts(cartToken = cartToken),
            expectedUnlistedProducts = createResponse.unlistedProducts.drop(1),
            state = UnlistedProduct.State.CREATED,
        )

        // Move to ORDERED state
        retailerUser.orderUnlistedProducts(unlistedProducts)

        assertThat(retailerUser.getUnlistedProducts(cartToken = cartToken).unlistedProductsByBrandToken).isEmpty()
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
            actualGetResponse = retailerUser.getUnlistedProducts(brandOrderToken = brandOrder.token),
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
            actualGetResponse = retailerUser.getUnlistedProducts(brandOrderToken = brandOrder.token),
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
            actualGetResponse = brandUser.getUnlistedProducts(brandOrderToken = brandOrder.token),
            expectedUnlistedProducts = createResponse.unlistedProducts.drop(1),
        )
    }

    @Test
    fun `only cart_token or brand_order_token needs to be provided`() {
        assertThatThrownBy {
            retailerUser.getUnlistedProducts(
                cartToken = null,
                brandOrderToken = null,
            )
        }.isBadRequest()

        assertThatThrownBy {
            retailerUser.getUnlistedProducts(
                cartToken = cartToken,
                brandOrderToken = brandOrderToken,
            )
        }.isBadRequest()
    }

    @Test
    fun `can only be used by retailers or brands`() {
        val basicUserTester = unlistedProductsUserTesterFactory.createBasicUser()

        assertThatThrownBy {
            basicUserTester.getUnlistedProducts(
                cartToken = cartToken,
            )
        }.isUnauthorized()

        assertThatThrownBy {
            basicUserTester.getUnlistedProducts(
                brandOrderToken = brandOrderToken,
            )
        }.isUnauthorized()
    }

    @Test
    fun `cannot get unlisted products for another retailer's cart`() {
        val attacker = unlistedProductsUserTesterFactory.createRetailer()
        testHelper.createCart(attacker.getRetailerToken())

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 1,
                cartToken = cartToken,
                brandToken = brandToken,
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        assertThatThrownBy {
            attacker.getUnlistedProducts(cartToken = cartToken)
        }.isUnauthorized()
    }

    @Test
    fun `can be invoked by backend monolith and only backend`() {
        val request = GetUnlistedProductsRequest(
            retailerToken = retailerUser.getRetailerToken().id,
            cartToken = cartToken.id,
        )

        val response = testHelper.createGrpcCartsServiceClient("backend")
            .GetUnlistedProducts()
            .executeBlocking(request)

        assertThat(response).isEqualTo(GetUnlistedProductsResponse())

        assertThatThrownBy {
            testHelper.createGrpcCartsServiceClient("catalogs")
                .GetUnlistedProducts()
                .executeBlocking(request)
        }
            .isGrpcException()
            .isStatus(status = GrpcStatus.PERMISSION_DENIED)
    }

    fun verifyGetUnlistedProductsResponse(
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
