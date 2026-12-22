package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.SearchFaireSourceProductsResponse
import com.faire.proto.data.Spacing
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceAtcMiniShopTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var layoutV3FaireSourceAtcMiniShopAction: GetLayoutV3FaireSourceAtcMiniShopAction

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setup() {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        retailerUser = retailerUserTesterFactory.create()
        cartToken = retailerUser.getRetailer().activeCartToken!!.toToken()
    }

    @Test
    fun `throws bad request when no product token is provided`() {
        val request = GetFaireSourceAtcMiniShopRequest(
            cartToken = cartToken.id,
            productTokens = listOf(),
        )
        assertThatThrownBy {
            layoutV3FaireSourceAtcMiniShopAction.getFaireSourceAtcMiniShop(request)
        }.isBadRequest()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns view layout with correct logging data`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 10,
                excludedProductTokens = listOf(anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = expectedProducts.map { RpcProduct(token = it.token.id) },
            ),
        )

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        val viewLayout = response.viewLayout!!
        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.FAIRE_SOURCE_ATC_MINI_SHOP)
            assertThat(containerIdentifier).isEqualTo(DisplayPageType.FAIRE_SOURCE_ATC_MINI_SHOP.name)
            assertThat(requestId).isNotNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns empty layout when search returns no products`() {
        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(Token.generate<PRODUCT>()),
        )

        val viewLayout = response.viewLayout!!
        assertThat(viewLayout.content).isEmpty()
        assertThat(viewLayout.loggingData).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns product tiles when search returns products`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 10,
                excludedProductTokens = listOf(anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = expectedProducts.map { RpcProduct(token = it.token.id) },
            ),
        )

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        val productTiles = response.viewLayout!!.content.single().directComponents().single().gridComponent!!.tiles
        assertThat(productTiles).hasSize(expectedProducts.size)

        val productTokens = productTiles.map { tile ->
            tile.productWithBrandInfoTile!!.product!!.product!!.token!!.toToken<PRODUCT>()
        }
        assertThat(productTokens).containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `pads the section from the screen edges for app clients`() {
        val anchorProductToken = setUpRecommendedProducts()

        val response = actionScopedRequestInformationProvider.asMobileClient(appVersion = "26.48.0") {
            retailerUser.getFaireSourceAtcMiniShop(
                cartToken = cartToken,
                productTokens = listOf(anchorProductToken),
            )
        }

        assertThat(response.viewLayout!!.content.single().style?.responsiveHorizontalPadding)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not pad the section for web clients`() {
        val anchorProductToken = setUpRecommendedProducts()

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        assertThat(response.viewLayout!!.content.single().style?.responsiveHorizontalPadding).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns product tiles without find similar metadata`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 10,
                excludedProductTokens = listOf(anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = expectedProducts.map { RpcProduct(token = it.token.id) },
            ),
        )

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        val productTiles = response.viewLayout!!.content.single()
            .directComponents().single()
            .gridComponent!!.tiles
            .map { tile -> tile.productWithBrandInfoTile!!.product!! }
        assertThat(productTiles).hasSize(expectedProducts.size)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `records product impressions when search returns products`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val expectedProductCandidateIdsByToken = expectedProducts.associate { product ->
            product.token.id to "candidate_${product.token.id}"
        }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 10,
                excludedProductTokens = listOf(anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = expectedProducts.map { product ->
                    RpcProduct(
                        token = product.token.id,
                        productCandidateId = expectedProductCandidateIdsByToken.getValue(product.token.id),
                    )
                },
            ),
        )

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        val impressionRequests = impressionTester.getImpressionRequests()
        with(impressionRequests.single()) {
            assertThat(requestId).isEqualTo(response.viewLayout!!.loggingData!!.requestId)
            assertThat(path).isEqualTo("/faire-source-atc-mini-shop")
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(productSurfaceContainers).isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID.name)
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).allSatisfy {
            assertThat(it.requestId).isEqualTo(impressionRequests.single().requestId)
        }
        val impressionProductTokens = productImpressions.map { it.productToken.toToken<PRODUCT>() }
        assertThat(impressionProductTokens).containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })
        assertThat(productImpressions.map { it.productToken to it.impressionId!! })
            .containsExactlyInAnyOrderElementsOf(expectedProductCandidateIdsByToken.map { it.key to it.value })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `records no product impressions when search returns no products`() {
        retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(Token.generate<PRODUCT>()),
        )

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `excludes products currently in cart from recommendations`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS, 2L)

        val brand = testSetupHelper.createBrand()
        val cartedProduct = testSetupHelper.createProductForBrand(brand.token)
        val nonCartedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = cartedProduct.token.id,
                        isCheckedOut = false,
                    ),
                ),
            ),
        )

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 4,
                excludedProductTokens = listOf(cartedProduct.token.id, anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = nonCartedProducts.map { RpcProduct(token = it.token.id) },
            ),
        )

        val response = retailerUser.getFaireSourceAtcMiniShop(
            cartToken = cartToken,
            productTokens = listOf(anchorProductToken),
        )

        val productTiles = response.viewLayout!!.content.single().directComponents().single().gridComponent!!.tiles
        val returnedProductTokens = productTiles.map { tile ->
            tile.productWithBrandInfoTile!!.product!!.product!!.token!!.toToken<PRODUCT>()
        }

        assertThat(returnedProductTokens).doesNotContain(cartedProduct.token)
        assertThat(returnedProductTokens).hasSize(2)
        assertThat(returnedProductTokens).isSubsetOf(nonCartedProducts.map { it.token })
    }

    private fun setUpRecommendedProducts(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        val recommendedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val anchorProductToken = testSetupHelper.createProductForBrand(brand.token).token

        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
                anchorProductTokens = listOf(anchorProductToken.id),
                maxNumResults = 10,
                excludedProductTokens = listOf(anchorProductToken.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = recommendedProducts.map { RpcProduct(token = it.token.id) },
            ),
        )
        return anchorProductToken
    }
}
