package com.faire.layout.actions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.GRID_COLUMN_SPACING
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.MOBILE_NUM_GRID_COLUMNS
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.NUM_GRID_COLUMNS
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.SearchFaireSourceProductsResponse
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTileProductInfoSection.ResponsiveArrangement.Arrangement
import com.faire.search.TestSearchServiceClient
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXPECTED_MAX_NUM_RESULTS = 16

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceCheckoutInterstitialTest {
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
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var otherBrandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        retailerUser = retailerUserTesterFactory.create()
        brandToken = testSetupHelper.createBrand().token
        otherBrandToken = testSetupHelper.createBrand().token
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns condensed renderable tiles with quick view and no favourite anchored on every carted product`() {
        val anchors = listOf(
            createCartedProduct(brandToken),
            createCartedProduct(otherBrandToken),
        )
        seedCartedProducts(anchors)
        val expectedProducts = List(NUM_GRID_COLUMNS) { testSetupHelper.createProductForBrand(brandToken).token }
        stubSearch(cartedProductTokens = anchors, products = expectedProducts)
        val savedProduct = expectedProducts.first()
        val boardToken = Token.generate<RETAILER_BOARD>()
        retailerUser.addProductsToBoard(setOf(savedProduct), boardToken)

        val response = retailerUser.getFaireSourceCheckoutInterstitial()

        val viewLayout = response.viewLayout!!
        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL)
            assertThat(containerIdentifier).isEqualTo(DisplayPageType.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL.name)
            assertThat(requestId).isNotNull()
        }
        val grid = viewLayout.content.single().directComponents().single().gridComponent!!
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(mobileAndAbove).isEqualTo(MOBILE_NUM_GRID_COLUMNS)
            assertThat(desktopAndAbove).isEqualTo(NUM_GRID_COLUMNS)
        }
        assertThat(grid.truncationBehaviour!!.none).isNotNull()
        assertThat(grid.style!!.columnSpacing).isEqualTo(GRID_COLUMN_SPACING)
        val tiles = grid.tiles.map { it.renderableProductTile!! }
        assertThat(tiles.map { it.metadata!!.productToken!!.toToken<PRODUCT>() })
            .containsExactlyInAnyOrderElementsOf(expectedProducts)
        assertThat(tiles).allSatisfy { tile ->
            with(tile.actions!!) {
                assertThat(secondaryCta!!.quickView).isNotNull()
                val ctaVisibility = secondaryCta!!.responsiveVisibility!!
                assertThat(ctaVisibility.mobileAndAbove).isFalse()
                assertThat(ctaVisibility.desktopAndAbove).isTrue()
                assertThat(primaryCta).isNull()
                assertThat(mediaOverlayTopEnd).isNull()
                assertThat(mediaOverlayBottomStart).isNull()
            }
            with(tile.productInfo!!) {
                assertThat(price!!.display!!.formattedWholesalePrice).isNotNull()
                assertThat(arrangement!!.mobileAndAbove).isEqualTo(Arrangement.COMPACT)
                assertThat(name!!.lineLimit!!.mobileAndAbove).isEqualTo(1)
            }
            assertThat(tile.brandInfo!!.variant!!.mobileAndAbove!!.condensed!!.name!!.brandName).isNotNull()
            assertThat(tile.tags?.legacyProgramLabels).isNull()
            assertThat(tile.media!!.optionsDetails).isNull()
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(requestId).isEqualTo(viewLayout.loggingData!!.requestId)
            assertThat(path).isEqualTo("/faire-source-checkout-interstitial")
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(productSurfaceContainers)
                .isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID.name)
        }
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).allSatisfy {
            assertThat(it.requestId).isEqualTo(impressionRequest.requestId)
        }
        assertThat(productImpressions.map { it.productToken.toToken<PRODUCT>() to it.impressionId })
            .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it to candidateId(it) })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `GET with a checkout brand excludes the other carted brands from search`() {
        val checkoutBrandProduct = createCartedProduct(brandToken)
        val otherBrandProduct = createCartedProduct(otherBrandToken)
        val anchors = listOf(checkoutBrandProduct, otherBrandProduct)
        seedCartedProducts(anchors, brandByProduct = mapOf(checkoutBrandProduct to brandToken, otherBrandProduct to otherBrandToken))
        val expectedProducts = List(NUM_GRID_COLUMNS) { testSetupHelper.createProductForBrand(brandToken).token }
        stubSearch(cartedProductTokens = anchors, products = expectedProducts, excludedBrandTokens = listOf(otherBrandToken))

        val response = retailerUser.getFaireSourceCheckoutInterstitial(checkoutBrandToken = brandToken)

        val grid = response.viewLayout!!.content.single().directComponents().single().gridComponent!!
        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken!!.toToken<PRODUCT>() })
            .containsExactlyInAnyOrderElementsOf(expectedProducts)
    }

    private fun createCartedProduct(brand: Token<BRAND>): Token<PRODUCT> =
        testSetupHelper.createProductForBrand(brand).token

    private fun seedCartedProducts(
        productTokens: List<Token<PRODUCT>>,
        brandByProduct: Map<Token<PRODUCT>, Token<BRAND>> = mapOf(),
    ) {
        streamingFeatureStoreServiceClient.setCartedProducts(
            productTokens.map { productToken ->
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = productToken.id,
                        isCheckedOut = false,
                        brandToken = brandByProduct[productToken]?.id,
                    ),
                )
            },
        )
    }

    private fun stubSearch(
        cartedProductTokens: List<Token<PRODUCT>>,
        products: List<Token<PRODUCT>>,
        excludedBrandTokens: List<Token<BRAND>> = listOf(),
    ) {
        val tokenIds = cartedProductTokens.map { it.id }
        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
                anchorProductTokens = tokenIds,
                maxNumResults = EXPECTED_MAX_NUM_RESULTS,
                excludedProductTokens = tokenIds,
                excludedBrandTokens = excludedBrandTokens.map { it.id },
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = products.map { RpcProduct(token = it.id, productCandidateId = candidateId(it)) },
            ),
        )
    }

    private fun candidateId(productToken: Token<PRODUCT>): String = "candidate_${productToken.id}"
}
