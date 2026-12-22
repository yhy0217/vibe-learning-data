package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.api.isGrpcException
import com.faire.api.isStatus
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetUnlistedProductCountRequest
import com.faire.carts.proto.GetUnlistedProductCountResponse
import com.faire.carts.proto.UnlistedProduct.State.CREATED
import com.faire.carts.proto.UnlistedProduct.State.ORDERED
import com.faire.carts.proto.UnlistedProduct.State.REJECTED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
import com.faire.unlisted_products.UnlistedProductsService.Companion.MAX_BRAND_ORDER_TOKEN_FOR_COUNT
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class GetUnlistedProductCountActionTest {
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

    @BeforeEach
    fun setup() {
        brandUser = unlistedProductsUserTesterFactory.createBrand()
        retailerUser = unlistedProductsUserTesterFactory.createRetailer()
    }

    @Test
    fun `throws if brandOrderTokens is empty`() {
        assertThatThrownBy {
            brandUser.getUnlistedProductCount(
                brandOrderTokens = listOf(),
            )
        }.isBadRequest("brandOrderTokens must be provided")
    }

    @Test
    fun `throws if brandOrderTokens greater than the limit`() {
        assertThatThrownBy {
            brandUser.getUnlistedProductCount(
                brandOrderTokens = List(MAX_BRAND_ORDER_TOKEN_FOR_COUNT + 1) { Token.generate() },
            )
        }.isBadRequest("brandOrderTokens must be less than or equal to $MAX_BRAND_ORDER_TOKEN_FOR_COUNT")
    }

    @Test
    @RunJobs
    fun `count works as expected`() {
        // ORDERED unlisted products
        val cartTokenOrdered = testHelper.createCart(retailerUser.getRetailerToken())
        val createdForOrder = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartTokenOrdered,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartTokenOrdered,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Order the unlisted products to move them to ORDERED state
        val brandOrder = retailerUser.orderUnlistedProducts(createdForOrder.unlistedProducts)
        val brandOrderToken = brandOrder.token

        val orderedUnlistedProducts = createdForOrder.copy(
            unlistedProducts = createdForOrder.unlistedProducts.map {
                it.copy(brandOrderToken = brandOrderToken.id)
            },
        )

        // set REJECTED state to the first unlisted product
        brandUser.rejectUnlistedProducts(
            unlistedProducts = orderedUnlistedProducts.unlistedProducts.drop(1),
        )

        // CREATED unlisted products
        val cartTokenCreated = testHelper.createCart(retailerUser.getRetailerToken())
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartTokenCreated,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartTokenCreated,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // ORDERED and REJECTED unlisted products with not states filter
        assertThat(
            brandUser.getUnlistedProductCount(
                brandOrderTokens = listOf(brandOrderToken),
            ),
        ).containsExactly(brandOrderToken to 2L)

        // ORDERED unlisted products with filter
        assertThat(
            brandUser.getUnlistedProductCount(
                brandOrderTokens = listOf(brandOrderToken),
                states = listOf(ORDERED),
            ),
        ).containsExactly(brandOrderToken to 1L)

        // REJECTED unlisted products with filter
        assertThat(
            brandUser.getUnlistedProductCount(
                brandOrderTokens = listOf(brandOrderToken),
                states = listOf(REJECTED),
            ),
        ).containsExactly(brandOrderToken to 1L)

        // CREATED unlisted products does not have a brand order token
        assertThat(
            brandUser.getUnlistedProductCount(
                brandOrderTokens = listOf(brandOrderToken),
                states = listOf(CREATED),
            ),
        ).isEmpty()
    }

    @Test
    fun `can be invoked by backend monolith and only backend`() {
        val request = GetUnlistedProductCountRequest(
            brandOrderTokens = listOf(Token.generate<BRAND_ORDER>().id),
        )
        val response = testHelper.createGrpcCartsServiceClient("backend")
            .GetUnlistedProductCount()
            .executeBlocking(request)

        assertThat(response).isEqualTo(GetUnlistedProductCountResponse())

        assertThatThrownBy {
            testHelper.createGrpcCartsServiceClient("catalogs")
                .GetUnlistedProductCount()
                .executeBlocking(request)
        }
            .isGrpcException()
            .isStatus(status = GrpcStatus.PERMISSION_DENIED)
    }
}
