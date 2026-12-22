package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.api.isGrpcException
import com.faire.api.isStatus
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.AssociateUnlistedProductsRequest
import com.faire.carts.proto.AssociateUnlistedProductsRequest.BrandOrderTokenCartTokenPair
import com.faire.carts.proto.AssociateUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct.State.CREATED
import com.faire.carts.proto.UnlistedProduct.State.ORDERED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.UNKNOWN
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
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
internal class AssociateUnlistedProductsActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var userTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    private lateinit var brandUser: UnlistedProductsUserTester
    private lateinit var retailerUser: UnlistedProductsUserTester

    @BeforeEach
    fun setup() {
        brandUser = userTesterFactory.createBrand()
        retailerUser = userTesterFactory.createRetailer()
    }

    @Test
    fun `validates the request correctly`() {
        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(),
            )
        }.isBadRequest("brandOrderTokenCartTokenPairs must not be empty")

        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(),
                ),
            )
        }.isBadRequest("brandToken must be provided")

        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(
                        brandToken = brandUser.getBrandToken().id,
                    ),
                ),
            )
        }.isBadRequest("brandOrderToken must be provided")

        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(
                        brandToken = brandUser.getBrandToken().id,
                        brandOrderToken = Token.generate<BRAND_ORDER>().id,
                    ),
                ),
            )
        }.isBadRequest("cartToken must be provided")

        val invalidToken = Token.generate<UNKNOWN>()
        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(
                        brandToken = invalidToken.id,
                        cartToken = Token.generate<CART>().id,
                        brandOrderToken = Token.generate<BRAND_ORDER>().id,
                    ),
                ),
            )
        }.isBadRequest("brandToken must be a valid token")

        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(
                        brandToken = brandUser.getBrandToken().id,
                        cartToken = Token.generate<CART>().id,
                        brandOrderToken = invalidToken.id,
                    ),
                ),
            )
        }.isBadRequest("brandOrderToken must be a valid token")

        assertThatThrownBy {
            brandUser.associateUnlistedProducts(
                associations = listOf(
                    BrandOrderTokenCartTokenPair(
                        brandToken = brandUser.getBrandToken().id,
                        cartToken = invalidToken.id,
                        brandOrderToken = Token.generate<BRAND_ORDER>().id,
                    ),
                ),
            )
        }.isBadRequest("cartToken must be a valid token")
    }

    @Test
    fun `association will be salved with the brand order token`() {
        val cartToken = testHelper.createCart(retailerUser.getRetailerToken())
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val createdUnlistedProducts = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartToken,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        testHelper.assertUnlistedProductsState(
            createdUnlistedProducts.unlistedProducts.map { it.token!!.toToken() },
            CREATED,
        )

        brandUser.associateUnlistedProducts(
            associations = listOf(
                BrandOrderTokenCartTokenPair(
                    brandToken = brandUser.getBrandToken().id,
                    cartToken = cartToken.id,
                    brandOrderToken = brandOrderToken.id,
                ),
            ),
        )

        testHelper.assertUnlistedProductsState(
            unlistedProductTokens = createdUnlistedProducts.unlistedProducts.map { it.token!!.toToken() },
            state = ORDERED,
            brandOrderToken = brandOrderToken,
        )
    }

    @Test
    @RunJobs
    fun `association will override even when ORDERED, but not other state`() {
        val cartToken = testHelper.createCart(retailerUser.getRetailerToken())
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val createdForOrder = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartToken,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Order the unlisted products first to get them into ORDERED state
        retailerUser.orderUnlistedProducts(createdForOrder.unlistedProducts)

        val orderedUnlistedProducts = createdForOrder

        val createdUnlistedProducts = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartToken,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        testHelper.assertUnlistedProductsState(
            orderedUnlistedProducts.unlistedProducts.map { it.token!!.toToken() },
            ORDERED,
        )
        testHelper.assertUnlistedProductsState(
            createdUnlistedProducts.unlistedProducts.map { it.token!!.toToken() },
            CREATED,
        )

        brandUser.associateUnlistedProducts(
            associations = listOf(
                BrandOrderTokenCartTokenPair(
                    brandToken = brandUser.getBrandToken().id,
                    cartToken = cartToken.id,
                    brandOrderToken = brandOrderToken.id,
                ),
            ),
        )

        testHelper.assertUnlistedProductsState(
            unlistedProductTokens = (orderedUnlistedProducts.unlistedProducts + createdUnlistedProducts.unlistedProducts)
                .map { it.token!!.toToken() },
            state = ORDERED,
            brandOrderToken = brandOrderToken,
        )
    }

    @Test
    fun `can be invoked by backend monolith and only backend`() {
        val request = AssociateUnlistedProductsRequest(
            listOf(
                BrandOrderTokenCartTokenPair(
                    brandToken = brandUser.getBrandToken().id,
                    cartToken = Token.generate<CART>().id,
                    brandOrderToken = Token.generate<BRAND_ORDER>().id,
                ),
            ),
        )

        val response = testHelper.createGrpcCartsServiceClient("backend")
            .AssociateUnlistedProducts()
            .executeBlocking(request)

        assertThat(response).isEqualTo(AssociateUnlistedProductsResponse())

        assertThatThrownBy {
            testHelper.createGrpcCartsServiceClient("catalogs")
                .AssociateUnlistedProducts()
                .executeBlocking(request)
        }
            .isGrpcException()
            .isStatus(status = GrpcStatus.PERMISSION_DENIED)
    }
}
