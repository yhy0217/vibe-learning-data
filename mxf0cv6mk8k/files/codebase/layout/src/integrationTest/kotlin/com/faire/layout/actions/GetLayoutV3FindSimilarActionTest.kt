package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.app.AppHeaders
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.fromJson
import com.faire.core.env.CoreConfigKey.SHOULD_RECORD_EMPLOYEE_IMPERSONATING_IMPRESSIONS
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.env.SystemVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponents
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.GetSimilarProductsResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductTileContainer
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER
import com.faire.proto.logging.ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PRIMARY_RESULTS
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_IMAGE_RESULTS_PRIMARY_RESULTS
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.search.SearchCoreSettings
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.google.common.hash.Hashing
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

private const val POST_SLOTTING_CANDIDATE_SET_ID = "kq5u8hpqx3tc4fmjdgbn"

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3FindSimilarActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioFactory: FindSimilarTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var systemVars: SystemVars

    @Inject
    @field:Named("find-similar-images-bucket-name")
    private lateinit var findSimilarImagesBucketName: String

    private lateinit var retailer: RetailerUserTester
    private lateinit var impersonatedRetailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var parentProduct: ProductEvent
    private lateinit var similarProducts: List<ProductEvent>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        parentProduct = testScenario.parentProduct
        similarProducts = testScenario.similarProducts
        retailer = retailerUserTesterFactory.create()
        impersonatedRetailer = adminUserTesterFactory.create().impersonateRetailer(retailer)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, false)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `find similar page includes findSimilarProductsMetadata on tiles only when toggle enabled`(
        enableFindSimilarOnFindSimilarPage: Boolean,
    ) {
        settingsMutator.writeSingleValue(
            SearchCoreSettings.FIND_SIMILAR_ON_FIND_SIMILAR_PAGE_260203,
            enableFindSimilarOnFindSimilarPage,
        )
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "parent query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_abc",
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)
        if (enableFindSimilarOnFindSimilarPage) {
            assertThat(productTiles).allSatisfy { tile ->
                // Find similar metadata should be present but without parent queries
                assertThat(tile.findSimilarProductsMetadata!!.rootImpressionId).isEqualTo("impression_abc")
                assertThat(tile.findSimilarProductsMetadata!!.recursionCounter).isEqualTo(1)
                assertThat(tile.findSimilarProductsMetadata!!.productSearchReferer).isNull()
            }
        } else {
            assertThat(productTiles).allSatisfy { tile ->
                assertThat(tile.findSimilarProductsMetadata).isNull()
            }
        }
    }

    @Test
    fun `image search includes findSimilarProductsMetadata on tiles`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(1))

        val imagePayload = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ"
        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            imageBase64 = imagePayload,
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(1)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
            assertThat(tile.findSimilarProductsMetadata!!.recursionCounter).isEqualTo(1)
        }
    }

    @Test
    fun `find similar page supports findSimilarProductsMetadata for recursion logging`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "parent query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_abc",
            findSimilarProductsMetadata = FindSimilarProductsMetadata(
                rootImpressionId = "impression_root",
                recursionCounter = 5,
            ),
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata!!.rootImpressionId).isEqualTo("impression_root")
            // Since the request is already on the 5th counter, next recursion value is 6.
            assertThat(tile.findSimilarProductsMetadata!!.recursionCounter).isEqualTo(6)
        }
    }

    @Test
    fun `throws bad request on validation failures`() {
        assertThatThrownBy {
            retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(),
                    parentQuery = "test query",
                    parentProductToken = "p_test",
                    parentImpressionId = "impression_123",
                ),
            )
        }.isBadRequest("Missing pageNumber")

        assertThatThrownBy {
            retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 1),
                    parentQuery = "test query",
                    parentProductToken = "p_test",
                    parentImpressionId = "impression_123",
                ),
            )
        }.isBadRequest("Page size should not be set")

        assertThatThrownBy {
            retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    parentQuery = "test query",
                    parentImpressionId = "impression_123",
                ),
            )
        }.isBadRequest("Exactly one of parent product token or imageBase64 must be provided")

        assertThatThrownBy {
            retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    parentQuery = "test query",
                    parentProductToken = "p_test",
                ),
            )
        }.isBadRequest("missing parent impression id")
    }

    @Test
    fun `GetSimilarProductsRequest rejects invalid oneof with both anchors`() {
        assertThatThrownBy {
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                parentProductToken = "p_test",
                imageBase64 = "abc",
                parentImpressionId = "impression_123",
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("At most one of parentProductToken, imageBase64")
    }

    @Test
    fun `find similar forwards imageBase64 to search RPC unchanged`() {
        val brand = testSetupHelper.createBrand()
        val similarProducts = List(3) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }

        val rpcProducts = similarProducts.map { product ->
            RpcProduct(
                token = product.token.id,
                productCandidateId = "candidate_${product.token.id}",
            )
        }
        searchServiceClient.addVisualSimilarRecommendedRpcProducts(rpcProducts)

        val imagePayload = "data:image/jpeg;base64,/9j/4AAQ_UNIQUE_TEST_PAYLOAD"
        val expectedFingerprint = Hashing.murmur3_128().hashString(imagePayload, Charsets.UTF_8).toString()
        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            imageBase64 = imagePayload,
        )

        retailer.getFindSimilarProducts(request)

        val captured = searchServiceClient.getLastSearchRecommendedVisualSimilarProductsRequest()
        assertThat(captured!!.imageBase64).isEqualTo(imagePayload)
        assertThat(captured.productToken).isNull()

        val recordedRequest = gson.fromJson<GetSimilarProductsRequest>(
            impressionTester.getImpressionRequests().single().request,
        )
        assertThat(recordedRequest.imageBase64).isEqualTo(expectedFingerprint)
    }

    @Test
    fun `image search returns similar product tiles without parent product banner`() {
        val brand = testSetupHelper.createBrand()
        val similarProducts = List(8) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }

        val rpcProducts = similarProducts.map { product ->
            RpcProduct(
                token = product.token.id,
                productCandidateId = "candidate_${product.token.id}",
            )
        }
        searchServiceClient.addVisualSimilarRecommendedRpcProducts(rpcProducts)
        searchServiceClient.overrideVisualSimilarPostSlottingCandidateSetId(POST_SLOTTING_CANDIDATE_SET_ID)

        val imagePayload = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ"
        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            imageBase64 = imagePayload,
        )

        val response = retailer.getFindSimilarProducts(request)
        assertThat(response.aboveFilterBarLayoutComponents).isNull()

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(60L)
            assertThat(totalResults).isEqualTo(8L)
            assertThat(pageCount).isEqualTo(1L)
        }

        val productTileComponents = response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(productTileComponents).hasSize(8)
        assertThat(productTileComponents.map { it.loggingData!!.componentName })
            .allMatch { it == SEARCH_IMAGE_RESULTS_PRIMARY_RESULTS.name }

        val tokensToNames = productTileComponents.map { component ->
            val pwb = component.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!!
            pwb.product!!.product!!.token to pwb.product!!.product!!.name
        }
        assertThat(tokensToNames).containsExactlyInAnyOrderElementsOf(
            similarProducts.map { it.token.id to it.name },
        )

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(8)
        assertThat(productImpressions.map { it.productSurfaceContainer })
            .allMatch { it == SEARCH_IMAGE_RESULTS_PRIMARY_RESULTS }
        assertThat(productImpressions.map { it.postSlottingCandidateSetId })
            .containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `find similar parent product banner uses renderable product tile without overlay actions when setting enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFindSimilarProducts(request)
        }

        val bannerComponents = response.aboveFilterBarLayoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(bannerComponents).hasSize(1)
        with(bannerComponents.single().tileWrapperComponent!!.tile!!) {
            assertThat(renderableProductTile).isNotNull()
            assertThat(productTile).isNull()
            assertThat(productWithBrandInfoTile).isNull()
            assertThat(renderableProductTile!!.layout!!.contentLayout)
                .isEqualTo(RenderableProductTileLayout.ContentLayout.HEADER)
            assertThat(renderableProductTile!!.actions).isNull()
            assertThat(onClick).hasSize(1)
            assertThat(onClick.first().navigate!!.link).contains("/product/${parentProduct.token.id}")
        }

        val gridTiles = response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(gridTiles).hasSize(3)
        assertThat(gridTiles).allSatisfy { component ->
            val tile = component.tileWrapperComponent!!.tile!!
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
    }

    @Test
    fun `returns products with layout configuration`() {
        val returnedSimilarProducts = similarProducts.take(10)
        addVisualSimilarRecommendedProducts(returnedSimilarProducts)

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        // pagination - web uses FindSimilarPageTemplates with pageSize=60
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(60L)
            assertThat(totalResults).isEqualTo(10L)
            assertThat(pageCount).isEqualTo(1L)
        }

        // aboveFilterBarLayoutComponents: header + banner (web page 1)
        with(response.aboveFilterBarLayoutComponents!!.components) {
            val headerComponents = getComponents<HeaderComponent>()
            assertThat(headerComponents).hasSize(1)
            val header = headerComponents.single()
            assertThat(header.loggingData!!.componentName).isEqualTo("find_similar_header")
            assertThat(header.headerComponent!!.title!!.text).isEqualTo("Similar products")

            val bannerComponents = getComponents<TileWrapperComponent>()
            assertThat(bannerComponents).hasSize(1)
            val bannerComponent = bannerComponents.single()
            assertThat(bannerComponent.loggingData!!.componentName).isEqualTo("FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER")
            assertThat(bannerComponent.loggingData!!.componentInstanceIdentifier).isEqualTo(parentProduct.token.id)
            assertThat(bannerComponent.loggingData!!.componentContainerDefinition?.productContainerDefinition).isEqualTo(
                ProductContainerDefinition(
                    productSurfaceContainer = FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
            val banner = bannerComponent.tileWrapperComponent!!
            val tile = banner.tile!!
            val productTile = tile.productTile!!
            assertThat(productTile.variant).isEqualTo(Tile.ProductTileVariant.HEADER)
            assertThat(productTile.product!!.product!!.name).isEqualTo(parentProduct.name)
        }

        with(response.aboveFilterBarLayoutComponents!!.layout!!.flowLayout!!) {
            assertThat(rowSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.SPACING_NONE,
                    tabletAndAbove = Spacing.SPACING_NONE,
                    desktopAndAbove = Spacing.SPACING_NONE,
                ),
            )
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            val layoutConfigs = responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.desktopAndAbove.take(2).map { it.componentIndex to it.componentWidth })
                .containsExactly(0 to 100F, 1 to 100F)
            assertThat(layoutConfigs.xLargeAndAbove.take(2).map { it.componentIndex to it.componentWidth })
                .containsExactly(0 to 100F, 1 to 100F)
            assertThat(layoutConfigs.tabletAndAbove.take(2).map { it.componentIndex to it.componentWidth })
                .containsExactly(0 to 100F, 1 to 100F)
            assertThat(layoutConfigs.mobileAndAbove.take(2).map { it.componentIndex to it.componentWidth })
                .containsExactly(0 to 100F, 1 to 100F)
        }

        // layoutComponents: tiles only
        with(response.layoutComponents!!.components) {
            val productTileComponents = getComponents<TileWrapperComponent>()
            assertThat(productTileComponents).hasSize(10)
            assertThat(productTileComponents.map { it.loggingData!!.componentName })
                .allMatch { it == FIND_SIMILAR_RESULTS_PRIMARY_RESULTS.name }
            assertThat(productTileComponents.map { it.loggingData!!.componentType })
                .allMatch { it == "TILE_WRAPPER_COMPONENT" }
            assertThat(productTileComponents.map { it.loggingData!!.requestId }).noneMatch { it.isNullOrEmpty() }
            assertThat(productTileComponents.take(3)).allMatch { it.isRequiredForInteractivity == true }
            assertThat(productTileComponents.drop(3)).allMatch { it.isRequiredForInteractivity == false }

            val productWithBrandTiles = productTileComponents
                .map { it.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!! }
            assertThat(
                productWithBrandTiles.map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.product!!.product!!.token to productWithBrandInfoTile.product!!.product!!.name
                },
            ).containsExactlyElementsOf(returnedSimilarProducts.map { it.token.id to it.name })
            assertThat(
                productWithBrandTiles.map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.brand!!.token to productWithBrandInfoTile.brand!!.name
                },
            ).containsExactlyElementsOf(List(10) { brand.token.id to brand.name })
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!) {
            assertThat(rowSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                ),
            )
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
        }
    }

    @Test
    fun `records impression request and product tile impressions`() {
        val returnedSimilarProducts = similarProducts.take(5)
        addVisualSimilarRecommendedProducts(returnedSimilarProducts)
        searchServiceClient.overrideVisualSimilarPostSlottingCandidateSetId(POST_SLOTTING_CANDIDATE_SET_ID)

        val getSimilarProductsRequest = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentEnglishQuery = "english query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
            referrerType = SearchRequestReferrerType.HOMEPAGE_RECENT_SEARCHES,
            findSimilarProductsMetadata = FindSimilarProductsMetadata(
                rootImpressionId = "root_impression",
                recursionCounter = 1,
            ),
        )

        val response = retailer.getFindSimilarProducts(getSimilarProductsRequest)

        // Verify impression request is recorded with correct request JSON
        val impressionRequest = impressionTester.getImpressionRequests().single()
        val recordedRequestId = impressionRequest.requestId
        with(impressionRequest) {
            assertThat(gson.fromJson<GetSimilarProductsRequest>(this.request)).isEqualTo(
                getSimilarProductsRequest.copy(
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60),
                ),
            )
            assertThat(path).isEqualTo("/find-similar")
            assertThat(requestId).isNotNull()
            assertThat(requestId).isEqualTo(response.layoutComponents?.components?.first()?.loggingData?.requestId)
            assertThat(retailerToken).isEqualTo(retailer.token.id)
        }
        val forwardedDataFetchIdentifiers = searchServiceClient.getLastSearchRecommendedVisualSimilarProductsRequest()!!
            .dataFetchIdentifiers!!
        assertThat(forwardedDataFetchIdentifiers.rootDataFetchId).isEqualTo(recordedRequestId)
        assertThat(impressionRequest.rootDataFetchId).isEqualTo(forwardedDataFetchIdentifiers.rootDataFetchId)
        assertThat(impressionRequest.serviceDataFetchId).isNotBlank()
        assertThat(impressionRequest.serviceDataFetchId).isNotEqualTo(recordedRequestId)

        // Verify product tile impressions are recorded
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(6)
        assertThat(productImpressions.map { it.rootDataFetchId }).containsOnly(recordedRequestId)
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(returnedSimilarProducts.map { it.token.id } + parentProduct.token.id)
        assertThat(productImpressions.map { it.path }).allMatch { it == "/find-similar" }
        with(productImpressions.single { it.productToken == parentProduct.token.id }) {
            assertThat(containerName).isEqualTo(ProductTileContainer.FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER.name)
            assertThat(productSurfaceContainer).isEqualTo(FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER)
            assertThat(postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
        }
        assertThat(productImpressions.filter { it.productToken != parentProduct.token.id }.map { it.containerName })
            .allMatch { it == FIND_SIMILAR_RESULTS_PRIMARY_RESULTS.name }
        assertThat(productImpressions.filter { it.productToken != parentProduct.token.id }.map { it.productSurfaceContainer })
            .allMatch { it == FIND_SIMILAR_RESULTS_PRIMARY_RESULTS }
        assertThat(productImpressions.filter { it.productToken != parentProduct.token.id }.map { it.postSlottingCandidateSetId })
            .containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
        assertThat(productImpressions.map { it.productContainerVariant })
            .allMatch { it == PRODUCT_CONTAINER_VARIANT_EMPTY }

        // Validate logging data on component tiles: requestId and impressionId match recorded impressions
        assertThat(productImpressions.map { it.requestId }).containsOnly(recordedRequestId)
        assertThat(productImpressions.map { it.impressionId }).noneMatch { it.isNullOrEmpty() }

        val gridTileComponents = response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
            .filter { it.loggingData?.componentName == FIND_SIMILAR_RESULTS_PRIMARY_RESULTS.name }
        assertThat(gridTileComponents).hasSize(5)
        assertThat(gridTileComponents.map { it.loggingData!!.requestId }).containsOnly(recordedRequestId)

        val productImpressionByToken = productImpressions.associateBy { it.productToken }
        for (component in gridTileComponents) {
            val leanProduct = component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
            val recordedImpression = productImpressionByToken[leanProduct!!.product?.token!!]
            assertThat(leanProduct.product?.impressionId).isEqualTo(recordedImpression!!.impressionId)
        }

        // Banner tile (above filter): requestId and impressionId match recorded impression
        val bannerComponents = response.aboveFilterBarLayoutComponents?.components?.getComponents<TileWrapperComponent>()
            ?: listOf()
        val bannerTile = bannerComponents.singleOrNull { it.tileWrapperComponent?.tile?.productTile != null }
        if (bannerTile != null) {
            assertThat(bannerTile.loggingData!!.requestId).isEqualTo(recordedRequestId)
            val bannerLeanProduct = bannerTile.tileWrapperComponent!!.tile!!.productTile!!.product!!
            assertThat(bannerLeanProduct.product?.impressionId).isNotNull()
            val bannerRecordedImpression = productImpressions.single { it.productToken == parentProduct.token.id }
            assertThat(bannerRecordedImpression.requestId).isEqualTo(recordedRequestId)
            assertThat(bannerLeanProduct.product?.impressionId).isEqualTo(bannerRecordedImpression.impressionId)
        }
    }

    @Test
    fun `parent product banner impression has no postSlottingCandidateSetId when search returns none`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(5))
        searchServiceClient.overrideVisualSimilarPostSlottingCandidateSetId(null)

        retailer.getFindSimilarProducts(
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                parentQuery = "test query",
                parentProductToken = parentProduct.token.id,
                parentImpressionId = "impression_123",
            ),
        )

        val productImpressions = impressionTester.getProductImpressions()
        val bannerImpression = productImpressions.single {
            it.productSurfaceContainer == FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER
        }
        assertThat(bannerImpression.postSlottingCandidateSetId).isNull()
        assertThat(productImpressions.map { it.postSlottingCandidateSetId }).containsOnlyNulls()
    }

    @Test
    fun `impression request sets default values for referrer and FindSimilarProductsMetadata`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(5))

        val getSimilarProductsRequest = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentEnglishQuery = "english query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
            referrerType = null,
            findSimilarProductsMetadata = null,
        )

        retailer.getFindSimilarProducts(getSimilarProductsRequest)

        // Verify impression request is recorded with correct request JSON
        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<GetSimilarProductsRequest>(this.request)).isEqualTo(
                getSimilarProductsRequest.copy(
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60),
                    referrerType = SearchRequestReferrerType.NONE,
                    findSimilarProductsMetadata = FindSimilarProductsMetadata(
                        rootImpressionId = "impression_123",
                        recursionCounter = 0,
                    ),
                ),
            )
        }
    }

    @Test
    fun `impression request records server-defined page size for every page on mobile`() {
        addVisualSimilarRecommendedProducts(similarProducts)

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            for (pageNumber in 1L..2L) {
                retailer.getFindSimilarProducts(
                    GetSimilarProductsRequest(
                        paginationData = RequestPaginationData(pageNumber = pageNumber),
                        parentProductToken = parentProduct.token.id,
                        parentImpressionId = "impression_123",
                    ),
                )

                val recordedRequest = gson.fromJson<GetSimilarProductsRequest>(
                    impressionTester.getImpressionRequests().single().request,
                )
                assertThat(recordedRequest.paginationData)
                    .isEqualTo(RequestPaginationData(pageNumber = pageNumber, pageSize = 10))
            }
        }
    }

    @Test
    fun `image anchor impression request stores fingerprint in imageBase64`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.addVisualSimilarRecommendedRpcProducts(
            products.map { RpcProduct(token = it.token.id, productCandidateId = "candidate_${it.token.id}") },
        )

        val imagePayload = "data:image/jpeg;base64,/9j/FINGERPRINT_TEST"
        val expectedFingerprint = Hashing.murmur3_128().hashString(imagePayload, Charsets.UTF_8).toString()

        retailer.getFindSimilarProducts(
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                imageBase64 = imagePayload,
            ),
        )

        val recordedRequest = gson.fromJson<GetSimilarProductsRequest>(
            impressionTester.getImpressionRequests().single().request,
        )
        assertThat(recordedRequest.imageBase64).isEqualTo(expectedFingerprint)

        // Upload is fire-and-forget — wait for it to land in S3
        await().atMost(2, TimeUnit.SECONDS)
            .until { s3Client.exists(findSimilarImagesBucketName, expectedFingerprint) }

        val storedBytes = s3Client.getInputStreamWithoutTemporaryFile(
            findSimilarImagesBucketName,
            expectedFingerprint,
        )!!.readAllBytes()
        assertThat(storedBytes).isEqualTo(imagePayload.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `image anchor impression request sets default referrer but no FindSimilarProductsMetadata`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.addVisualSimilarRecommendedRpcProducts(
            products.map { RpcProduct(token = it.token.id, productCandidateId = "candidate_${it.token.id}") },
        )

        val imagePayload = "data:image/jpeg;base64,/9j/METADATA_TEST"
        retailer.getFindSimilarProducts(
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                imageBase64 = imagePayload,
                referrerType = null,
            ),
        )

        val recordedRequest = gson.fromJson<GetSimilarProductsRequest>(
            impressionTester.getImpressionRequests().single().request,
        )
        assertThat(recordedRequest.referrerType).isEqualTo(SearchRequestReferrerType.NONE)
        assertThat(recordedRequest.findSimilarProductsMetadata).isNull()
    }

    @Test
    fun `returns empty page response when no similar products found`() {
        // Do NOT add recommended products - this will return empty results
        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val emptyResponse = retailer.getFindSimilarProducts(request)

        // Verify empty page response has the no results header (with title and subtitle)
        val components = emptyResponse.layoutComponents!!.components
        val headerComponents = components.getComponents<HeaderComponent>()
        assertThat(headerComponents).hasSize(1)
        with(headerComponents.single()) {
            assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(headerComponent!!.title!!.text)
                .isEqualTo("No results for this product yet")
            assertThat(headerComponent!!.subTitle!!.text)
                .isEqualTo("Check back later. Other products should return results.")
        }

        // Verify no product banner in empty page response
        val bannerComponents = components.getComponents<TileWrapperComponent>()
        assertThat(bannerComponents).isEmpty()

        // Verify no product tiles
        val productTileComponents = components.getComponents<TileWrapperComponent>()
        assertThat(productTileComponents).isEmpty()

        // Verify impression request is still recorded for empty results
        with(impressionTester.getImpressionRequests().single()) {
            assertThat(path).isEqualTo("/find-similar")
            assertThat(requestId).isNotNull()
            assertThat(retailerToken).isEqualTo(retailer.token.id)
            assertThat(gson.fromJson<GetSimilarProductsRequest>(this.request).paginationData)
                .isEqualTo(RequestPaginationData(pageNumber = 1, pageSize = 60))
        }

        // Verify no product impressions are recorded (since there are no products)
        assertThat(impressionTester.getProductImpressions()).isEmpty()
    }

    @Test
    fun `fallback returns brand products for impersonated users in non-production`() {
        val brandProducts = similarProducts.take(5)

        // Do NOT add recommended products - this will trigger the fallback
        // Instead, set up the brand products that should be returned by the fallback
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )
        searchServiceClient.overrideVisualSimilarPostSlottingCandidateSetId(POST_SLOTTING_CANDIDATE_SET_ID)
        systemVars.overrideConfigValue(SHOULD_RECORD_EMPLOYEE_IMPERSONATING_IMPRESSIONS, "true")

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = impersonatedRetailer.getFindSimilarProducts(request)

        // aboveFilterBarLayoutComponents: header + banner
        val aboveFilterComponents = response.aboveFilterBarLayoutComponents!!.components
        val headerComponents = aboveFilterComponents.getComponents<HeaderComponent>()
        assertThat(headerComponents).hasSize(1)
        assertThat(headerComponents.single().loggingData!!.componentName).isEqualTo("find_similar_header")

        val bannerComponents = aboveFilterComponents.getComponents<TileWrapperComponent>()
        assertThat(bannerComponents).hasSize(1)
        with(bannerComponents.single()) {
            assertThat(loggingData!!.componentName).isEqualTo("FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER")
            assertThat(loggingData!!.componentContainerDefinition?.productContainerDefinition).isEqualTo(
                ProductContainerDefinition(
                    productSurfaceContainer = FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        }

        // layoutComponents: products from fallback
        val productTileComponents = response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(productTileComponents).hasSize(5)

        val returnedProductTokens = productTileComponents
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
        assertThat(returnedProductTokens).containsExactlyInAnyOrderElementsOf(brandProducts.map { it.token.id })

        val fallbackImpressions = impressionTester.getProductImpressions()
            .filter { it.productSurfaceContainer == FIND_SIMILAR_RESULTS_PRIMARY_RESULTS }
        assertThat(fallbackImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(brandProducts.map { it.token.id })
        assertThat(fallbackImpressions.map { it.postSlottingCandidateSetId }).containsOnlyNulls()
    }

    @Test
    fun `returns empty page for impersonated users in production`() {
        val brandProducts = similarProducts.take(5)

        // Set up brand products (would be used by fallback if enabled)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        // Run in production environment - fallback should be disabled
        env.of(PRODUCTION) {
            val emptyResponse = impersonatedRetailer.getFindSimilarProducts(request)

            // Verify empty page response even for impersonated users in production
            val prodComponents = emptyResponse.layoutComponents!!.components
            val prodHeaderComponents = prodComponents.getComponents<HeaderComponent>()
            assertThat(prodHeaderComponents).hasSize(1)
            with(prodHeaderComponents.single()) {
                assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
                assertThat(headerComponent!!.title!!.text)
                    .isEqualTo("No results for this product yet")
                assertThat(headerComponent!!.subTitle!!.text)
                    .isEqualTo("Check back later. Other products should return results.")
            }

            // Verify no product tiles are returned (fallback is disabled in production)
            val prodProductTileComponents = prodComponents.getComponents<TileWrapperComponent>()
            assertThat(prodProductTileComponents).isEmpty()
        }
    }

    @Test
    fun `returns empty page for non-impersonated users in non-production`() {
        val brandProducts = similarProducts.take(5)

        // Set up brand products (would be used by fallback if user was impersonated)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        // Test as regular (non-impersonated) user
        val emptyResponse = retailer.getFindSimilarProducts(request)

        // Verify empty page response for non-impersonated users
        val components = emptyResponse.layoutComponents!!.components
        val headerComponents = components.getComponents<HeaderComponent>()
        assertThat(headerComponents).hasSize(1)
        with(headerComponents.single()) {
            assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(headerComponent!!.title!!.text)
                .isEqualTo("No results for this product yet")
            assertThat(headerComponent!!.subTitle!!.text)
                .isEqualTo("Check back later. Other products should return results.")
        }

        // Verify no product tiles (fallback is disabled for non-impersonated users)
        val productTileComponents = components.getComponents<TileWrapperComponent>()
        assertThat(productTileComponents).isEmpty()
    }

    @Test
    fun `records cachedRequestId in impression requests when present in search response`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(3))
        searchServiceClient.setCachedRequestIdForRecommendedProducts("cached_request_id_123")

        val getSimilarProductsRequest = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        retailer.getFindSimilarProducts(getSimilarProductsRequest)

        // Verify cachedRequestId is recorded in impression request
        with(impressionTester.getImpressionRequests().single()) {
            assertThat(cachedRequestId).isEqualTo("cached_request_id_123")
        }

        // Verify cachedRequestId is recorded in product impressions
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(4)
        assertThat(productImpressions.map { it.cachedRequestId })
            .allMatch { it == "cached_request_id_123" }
    }

    @Test
    fun `banner has R spacing when grid immersion is enabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        // Verify banner component has Spacing.R for horizontal padding when XP is enabled
        val bannerComponents = response.aboveFilterBarLayoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(bannerComponents).hasSize(1)
        with(bannerComponents.single()) {
            assertThat(style?.responsiveHorizontalSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
        }
    }

    @Test
    fun `banner has no spacing when grid immersion is disabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        // Verify banner component has SPACING_NONE for horizontal padding when XP is disabled
        val bannerComponents = response.aboveFilterBarLayoutComponents!!.components.getComponents<TileWrapperComponent>()
        assertThat(bannerComponents).hasSize(1)
        with(bannerComponents.single()) {
            assertThat(style?.responsiveHorizontalSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        }
    }

    @Test
    fun `pagination returns different products for each page`() {
        // Create 11 products to test pagination with mApp server-defined page size of 10
        val allProducts = similarProducts
        // Add recommended products inside the mobile client context
        addVisualSimilarRecommendedProducts(allProducts)

        // Simulate mApp requests - pageSize is determined by server via pageTemplateSelector
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            // Request page 1 (no pageSize specified - server determines it via MobileAppFindSimilarPageTemplates)
            val page1Response = retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    parentQuery = "test query",
                    parentProductToken = parentProduct.token.id,
                    parentImpressionId = "impression_123",
                ),
            )

            // Verify pagination data for page 1 - server should use mApp page size of 10
            with(page1Response.paginationData!!) {
                assertThat(pageNumber).isEqualTo(1)
                assertThat(pageSize).isEqualTo(10L)
                assertThat(totalResults).isEqualTo(11L)
                assertThat(pageCount).isEqualTo(2L)
            }

            // Mobile header: TileWrapperComponent only (no HeaderComponent) in aboveFilterBarLayoutComponents
            val page1BannerComponents = page1Response.aboveFilterBarLayoutComponents!!.components.getComponents<TileWrapperComponent>()
            assertThat(page1BannerComponents).hasSize(1)
            with(page1BannerComponents.single()) {
                assertThat(loggingData!!.componentName).isEqualTo("FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER")
                assertThat(loggingData!!.componentInstanceIdentifier).isEqualTo(parentProduct.token.id)
                assertThat(loggingData!!.componentContainerDefinition?.productContainerDefinition).isEqualTo(
                    ProductContainerDefinition(
                        productSurfaceContainer = FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER,
                        productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                )
                // Verify the header tile shows parent product info
                val tile = tileWrapperComponent!!.tile!!
                val productTile = tile.productTile!!
                assertThat(productTile.variant).isEqualTo(Tile.ProductTileVariant.HEADER)
                assertThat(productTile.product!!.product!!.name).isEqualTo(parentProduct.name)
                assertThat(productTile.product!!.bestImage?.url).isNotEmpty()
                // Verify onClick contains navigation to PDP with requestId, impressionId, refS (mobile only)
                assertThat(tile.onClick).isNotEmpty()
                val pdpLink = tile.onClick.first().navigate!!.link
                assertThat(pdpLink).contains("/product/${parentProduct.token.id}")
                assertThat(pdpLink).contains("requestId=")
                assertThat(pdpLink).contains("impressionId=impression_123")
                assertThat(pdpLink).contains("refS=test%20query")
            }

            // Verify page 1 has 10 products (in layoutComponents)
            val page1ProductComponents = page1Response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
            assertThat(page1ProductComponents).hasSize(10)

            val page1ProductTokens = page1ProductComponents
                .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product?.product?.token }
            assertThat(page1ProductTokens).containsExactlyElementsOf(allProducts.take(10).map { it.token.id })

            // Above-filter layout: one component (banner) at 100% for all viewports
            with(page1Response.aboveFilterBarLayoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
                assertThat(mobileAndAbove.first().componentIndex).isEqualTo(0)
                assertThat(mobileAndAbove.first().componentWidth).isEqualTo(100F)
                assertThat(tabletAndAbove.first().componentIndex).isEqualTo(0)
                assertThat(tabletAndAbove.first().componentWidth).isEqualTo(100F)
                assertThat(desktopAndAbove.first().componentIndex).isEqualTo(0)
                assertThat(desktopAndAbove.first().componentWidth).isEqualTo(100F)
                assertThat(xLargeAndAbove.first().componentIndex).isEqualTo(0)
                assertThat(xLargeAndAbove.first().componentWidth).isEqualTo(100F)
            }

            // Request page 2
            val page2Response = retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 2),
                    parentQuery = "test query",
                    parentProductToken = parentProduct.token.id,
                    parentImpressionId = "impression_123",
                ),
            )

            // Verify pagination data for page 2
            with(page2Response.paginationData!!) {
                assertThat(pageNumber).isEqualTo(2)
                assertThat(pageSize).isEqualTo(10L)
                assertThat(totalResults).isEqualTo(11L)
                assertThat(pageCount).isEqualTo(2L)
            }

            // Verify page 2 has no above-filter components (they only appear on page 1)
            assertThat(page2Response.aboveFilterBarLayoutComponents).isNull()

            // Verify page 2 has 1 product
            val page2ProductComponents = page2Response.layoutComponents!!.components.getComponents<TileWrapperComponent>()
            assertThat(page2ProductComponents).hasSize(1)

            val page2ProductTokens = page2ProductComponents
                .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product?.product?.token }
            assertThat(page2ProductTokens).containsExactlyElementsOf(allProducts.drop(10).map { it.token.id })

            // Ensure no overlap between pages
            assertThat(page1ProductTokens).doesNotContainAnyElementsOf(page2ProductTokens)

            // Request page 3
            val page3Response = retailer.getFindSimilarProducts(
                GetSimilarProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 3),
                    parentQuery = "test query",
                    parentProductToken = parentProduct.token.id,
                    parentImpressionId = "impression_123",
                ),
            )

            // Verify page 3 shows empty page response
            val page3Components = page3Response.layoutComponents!!.components
            val page3HeaderComponents = page3Components.getComponents<HeaderComponent>()
            assertThat(page3HeaderComponents).hasSize(1)
            with(page3HeaderComponents.single()) {
                assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
                assertThat(headerComponent!!.title!!.text)
                    .isEqualTo("No results for this product yet")
                assertThat(headerComponent!!.subTitle!!.text)
                    .isEqualTo("Check back later. Other products should return results.")
            }

            // Verify no product tiles on page 3
            val page3ProductComponents = page3Components.getComponents<TileWrapperComponent>()
            assertThat(page3ProductComponents).isEmpty()
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `find similar page applies grid immersion container style when experiment enabled`(
        enableGridImmersion: Boolean,
    ) {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, enableGridImmersion)
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)

        val expectedContainerStyle = if (enableGridImmersion) {
            LeanProductTile.ContainerStyle.IMMERSIVE
        } else {
            LeanProductTile.ContainerStyle.DEFAULT
        }
        assertThat(productTiles.map { it.containerStyle })
            .containsOnly(expectedContainerStyle)
    }

    @Test
    fun `returns retrieval debug info when returnDebugInfo is true`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
            returnDebugInfo = true,
        )

        val response = retailer.getFindSimilarProducts(request)

        // Verify that top-level retrieval debug info queries are returned
        assertThat(response.retrievalDebugInfoQueries).isNotEmpty()
        assertThat(response.retrievalDebugInfoQueries.first().namedQuery).isEqualTo("test_query")

        // Verify that debug info is returned on each product tile
        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.retrievalAndRankingDebugInfo).isNotNull()
            with(tile.retrievalAndRankingDebugInfo!!) {
                assertThat(retrievalDebugInfo!!.selectedSource!!.rank).isGreaterThan(0)
            }
        }
    }

    @Test
    fun `does not return retrieval debug info when returnDebugInfo is false`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
            returnDebugInfo = false,
        )

        val response = retailer.getFindSimilarProducts(request)

        // Verify that debug info is NOT returned on product tiles
        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.retrievalAndRankingDebugInfo).isNull()
        }
    }

    @Test
    fun `does not return retrieval debug info when returnDebugInfo is not set`() {
        addVisualSimilarRecommendedProducts(similarProducts.take(3))

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
            // returnDebugInfo not set
        )

        val response = retailer.getFindSimilarProducts(request)

        // Verify that debug info is NOT returned on product tiles
        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.retrievalAndRankingDebugInfo).isNull()
        }
    }

    @Test
    fun `find similar page sets imageOrientation to PORTRAIT when threshold met`() {
        // Set threshold to 50% so products with vertical images will meet it
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)

        // Create products with vertical images (height > width)
        val similarProducts = List(5) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "vertical_$i.jpg",
                        width = 400L,
                        height = 500L, // Vertical image
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }

        addVisualSimilarRecommendedProducts(similarProducts)

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(5)
        assertThat(productTiles.map { it.imageOrientation })
            .containsOnly(LeanProductTile.ImageOrientation.PORTRAIT)
    }

    @Test
    fun `find similar page does not set imageOrientation when threshold is not met`() {
        // Set threshold to 90% which won't be met with 50% vertical images
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 90.0)

        // Create mix of vertical and square images - only 50% are vertical, below 90% threshold
        val verticalProducts = List(3) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "vertical_$i.jpg",
                        width = 400L,
                        height = 500L, // Vertical image
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }
        val squareProducts = List(3) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "square_$i.jpg",
                        width = 500L,
                        height = 500L, // Square image
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }
        val similarProducts = verticalProducts + squareProducts

        addVisualSimilarRecommendedProducts(similarProducts)

        val request = GetSimilarProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            parentQuery = "test query",
            parentProductToken = parentProduct.token.id,
            parentImpressionId = "impression_123",
        )

        val response = retailer.getFindSimilarProducts(request)

        val productTiles = response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }

        assertThat(productTiles).hasSize(6)
        // imageOrientation should be null when threshold is not met
        assertThat(productTiles.map { it.imageOrientation })
            .containsOnly(null)
    }

    @Test
    fun `renderable find similar grid tiles use PORTRAIT aspect ratio when mix threshold is met`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)

        val similarProducts = List(5) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "vertical_$i.jpg",
                        width = 400L,
                        height = 500L,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }

        addVisualSimilarRecommendedProducts(similarProducts)

        val response = retailer.getFindSimilarProducts(
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                parentQuery = "test query",
                parentProductToken = parentProduct.token.id,
                parentImpressionId = "impression_123",
            ),
        )

        val productTiles = extractRenderableGridTiles(response)

        assertThat(productTiles).hasSize(5)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.media!!.aspectRatio)
                .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT)
        }
    }

    @Test
    fun `renderable find similar grid tiles use SQUARE aspect ratio when mix threshold is not met`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 90.0)

        val verticalProducts = List(3) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "vertical_$i.jpg",
                        width = 400L,
                        height = 500L,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }
        val squareProducts = List(3) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "square_$i.jpg",
                        width = 500L,
                        height = 500L,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }

        addVisualSimilarRecommendedProducts(verticalProducts + squareProducts)

        val response = retailer.getFindSimilarProducts(
            GetSimilarProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                parentQuery = "test query",
                parentProductToken = parentProduct.token.id,
                parentImpressionId = "impression_123",
            ),
        )

        val productTiles = extractRenderableGridTiles(response)

        assertThat(productTiles).hasSize(6)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.media!!.aspectRatio)
                .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
        }
    }

    @Test
    fun `view layout returns view layout with productToken as viewInstanceIdentifier`() {
        val response = retailer.getFindSimilarViewLayout(parentProductToken = parentProduct.token.id)

        val loggingData = response.viewLayout!!.loggingData
        assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo(parentProduct.token.id)
    }

    @Test
    fun `view layout falls back to image_search as viewInstanceIdentifier when productToken is null`() {
        val response = retailer.getFindSimilarViewLayout(parentProductToken = null)

        val loggingData = response.viewLayout!!.loggingData
        assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo("image_search")
    }

    private fun extractRenderableGridTiles(
        response: GetSimilarProductsResponse,
    ): List<RenderableProductTile> {
        return response.layoutComponents!!.getComponentsInRenderedOrder()
            .desktopAndAbove
            .getComponents<TileWrapperComponent>()
            .mapNotNull { it.tileWrapperComponent?.tile?.renderableProductTile }
    }

    private fun addVisualSimilarRecommendedProducts(products: List<ProductEvent>) {
        searchServiceClient.addVisualSimilarRecommendedRpcProducts(
            products.map { product ->
                RpcProduct(
                    token = product.token.id,
                    productCandidateId = "candidate_${product.token.id}",
                )
            },
        )
    }

    private data class FindSimilarTestScenario(
        val brand: BrandEvent,
        val parentProduct: ProductEvent,
        val similarProducts: List<ProductEvent>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject private constructor(
            private val categoriesTestScenarioFactory: CategoriesTestScenario.Factory,
            private val settingsMutator: SettingsMutator,
            private val testSetupHelper: TestSetupHelper,
        ) : TestScenarioFactory<FindSimilarTestScenario>() {
            override fun create(): FindSimilarTestScenario {
                composeWith(categoriesTestScenarioFactory)
                val brand = testSetupHelper.createBrand(initialProductCount = 0)
                val parentProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
                val similarProducts = List(11) {
                    testSetupHelper.createProductForBrand(brandToken = brand.token)
                }

                settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

                return FindSimilarTestScenario(
                    brand = brand,
                    parentProduct = parentProduct,
                    similarProducts = similarProducts,
                )
            }
        }
    }
}
