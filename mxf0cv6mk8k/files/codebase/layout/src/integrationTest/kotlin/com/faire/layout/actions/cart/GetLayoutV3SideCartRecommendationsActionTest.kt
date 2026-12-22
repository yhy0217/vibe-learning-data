package com.faire.layout.actions.cart

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.cart.SideCartRecommendationsResponse
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GetLayoutV3SideCartRecommendationsActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailer: RetailerUserTester
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118, false)
        retailer = retailerUserTesterFactory.create()
        cartToken = retailer.getRetailer().activeCartToken!!.toToken()
    }

    @Test
    fun `returns ranked tiles for products in the retailer's active cart`() {
        val brand = testSetupHelper.createBrand()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brand.token,
            retailerToken = retailer.token,
            productToken = cartedProduct.token,
        )
        val recommended = testSetupHelper.createProductForBrand(brandToken = brand.token)
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            listOf(RpcProductProto(token = recommended.token.id)),
        )

        val response = retailer.getSideCartRecommendations(brand.token)

        assertThat(response.requestId).isNotBlank()
        assertThat(response.title).isEqualTo("Complete your cart")
        assertThat(response.showVerticalImagery).isFalse()
        assertThat(response.productTiles.map { it.product?.token }).containsExactly(recommended.token.id)
        assertThat(response.renderableProductTiles).isEmpty()

        val request = searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()!!
        assertThat(request.anchorProductTokens).containsExactly(cartedProduct.token.id)

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.productToken }).containsExactly(recommended.token.id)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.containerName).isEqualTo("brand_side_cart_product_recommendations")
            assertThat(impression.requestId).isEqualTo(response.requestId)
            assertThat(impression.path).isEqualTo("/api/recommendations/side_cart/$cartToken/brand/${brand.token}")
        }
    }

    @Test
    fun `returns only renderable tiles in legacy order when renderable side cart tiles are enabled`() {
        val brand = testSetupHelper.createBrand()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brand.token,
            retailerToken = retailer.token,
            productToken = cartedProduct.token,
        )
        val recommended = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            recommended.map { RpcProductProto(token = it.token.id) },
        )

        val legacy = retailer.getSideCartRecommendations(brand.token)
        with(legacy) {
            assertThat(productTiles.map { it.product!!.token })
                .containsExactlyInAnyOrderElementsOf(recommended.map { it.token.id })
            assertThat(renderableProductTiles).isEmpty()
        }
        impressionTester.clear()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118, true)
        val response = retailer.getSideCartRecommendations(brand.token)

        with(response) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.metadata!!.productToken })
                .containsExactlyElementsOf(legacy.productTiles.map { it.product!!.token })
        }
        assertThat(impressionTester.getProductImpressions().map { it.impressionId })
            .doesNotContainNull()
            .doesNotHaveDuplicates()
            .containsExactlyInAnyOrderElementsOf(
                response.renderableProductTiles.map { it.metadata!!.loggingMetadata!!.impressionId },
            )
    }

    @Test
    fun `returns empty response when the brand has no items in the retailer's cart`() {
        val brand = testSetupHelper.createBrand()

        val response = retailer.getSideCartRecommendations(brand.token)

        assertThat(response).isEqualTo(SideCartRecommendationsResponse())
        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()).isNull()
    }
}
