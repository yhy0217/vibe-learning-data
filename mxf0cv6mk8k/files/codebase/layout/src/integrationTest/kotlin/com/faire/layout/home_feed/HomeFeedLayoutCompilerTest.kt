package com.faire.layout.home_feed

import com.faire.badges.GuidepostSetting.PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout.OnClickEventNames.HOME_FEED
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.retailers.off_faire_match.RetailerOffFaireMatchTestHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutCompilerRecommendersLookup
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Component
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Spacing
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import com.faire.search.HomeFeedConstants.HOME_FEED_RETRIEVAL_SIZE
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val PAGE_SIZE = 4
private const val REQUEST_ID = "request-123"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedLayoutCompilerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var homeFeedLayoutCompiler: HomeFeedLayoutCompiler

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var recommendersLookup: LayoutCompilerRecommendersLookup

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var productBISignalsDynamoBackedDataProvider: ProductBISignalsDynamoBackedDataProvider

    @Inject
    private lateinit var retailerOffFaireMatchTestHelper: RetailerOffFaireMatchTestHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var products: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        products = (1..2 * PAGE_SIZE).map { testSetupHelper.createProductForBrand(brand.token) }
        searchServiceClient.addRecommendedRpcProducts(
            products.mapIndexed { index, product ->
                RpcProductProto(
                    token = product.token.id,
                    productCandidateId = "impression_$index",
                    isPromoted = false,
                )
            },
        )
    }

    @Test
    fun `title and grid recommenders are bound to the compiler in template order`() {
        val recommenders = recommendersLookup.getProducerBasedRecommenders(HomeFeedLayoutCompiler::class.java)
        assertThat(recommenders.map { it::class.simpleName })
            .containsExactly(
                "HomeFeedTitleProducerRecommender",
                "HomeFeedGridProducerRecommender",
                "HomeFeedStoresLikeYoursProducerRecommender",
            )
    }

    @Test
    fun `first batch returns the title above the filter bar and the tile grid with expected FlowLayout geometry`() {
        val response = getFilteredComponents(pageNumber = 1)

        assertThat(response.aboveFilterBarLayoutComponents!!.components.single().headerComponent).isNotNull()
        with(response.aboveFilterBarLayoutComponents!!.layout!!.stackLayout!!.rowSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(desktopAndAbove).isEqualTo(Spacing.L)
        }

        val gridComponents = response.layoutComponents!!.components
        assertThat(gridComponents).hasSize(PAGE_SIZE)
        assertThat(gridComponents).allSatisfy {
            assertThat(it.tileWrapperComponent).isNotNull()
            assertThat(it.loggingData!!.componentName).isEqualTo(HOME_FEED)
        }
        assertThat(gridComponents.map { it.isRequiredForInteractivity })
            .containsExactly(true, true, true, false)
        assertThat(tokensOf(gridComponents))
            .containsExactlyInAnyOrderElementsOf(products.take(PAGE_SIZE).map { it.token.toString() })

        val flowLayout = response.layoutComponents!!.layout!!.flowLayout!!
        assertThat(flowLayout.rowSpacing).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.SPACING_NONE,
                tabletAndAbove = Spacing.SPACING_NONE,
                desktopAndAbove = Spacing.SPACING_NONE,
            ),
        )
        assertThat(flowLayout.columnSpacing).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.XXS,
                tabletAndAbove = Spacing.R,
                desktopAndAbove = Spacing.R,
            ),
        )
        val expectedComponentIndices = List(PAGE_SIZE) { it }
        with(flowLayout.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(expectedComponentIndices)
            assertThat(mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(PAGE_SIZE) { 50f })
            assertThat(tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(expectedComponentIndices)
            assertThat(tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(PAGE_SIZE) { 20f })
            assertThat(desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(expectedComponentIndices)
            assertThat(desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(PAGE_SIZE) { 20f })
            assertThat(xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(expectedComponentIndices)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(PAGE_SIZE) { 16.6f })
        }

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(pageCount).isEqualTo(HOME_FEED_RETRIEVAL_SIZE.toLong() / PAGE_SIZE)
            assertThat(totalResults).isEqualTo(HOME_FEED_RETRIEVAL_SIZE.toLong())
        }
    }

    @Test
    fun `first batch records one impression request row and per-tile rows at feed positions`() {
        val response = getFilteredComponents(pageNumber = 1)

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.path).isEqualTo("/retailer-homepage")
        assertThat(impressionRequest.requestId).isEqualTo(REQUEST_ID)

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(PAGE_SIZE)
        assertThat(productImpressions.map { it.path }).containsOnly("/retailer-homepage/homepage_home_feed")
        assertThat(productImpressions.map { it.requestId }).containsOnly(REQUEST_ID)
        assertThat(productImpressions.map { it.position }).containsExactlyElementsOf((1..PAGE_SIZE).toList())
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyElementsOf(tokensOf(response.layoutComponents!!.components))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `grid products use the container style selected by grid immersion`(isGridImmersionEnabled: Boolean) {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, isGridImmersionEnabled)

        val productTiles = getFilteredComponents(pageNumber = 1).layoutComponents!!.components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!
        }

        val expectedContainerStyle = if (isGridImmersionEnabled) {
            LeanProductTile.ContainerStyle.IMMERSIVE
        } else {
            LeanProductTile.ContainerStyle.DEFAULT
        }
        assertThat(productTiles).hasSize(PAGE_SIZE)
        assertThat(productTiles.map { it.containerStyle }).containsOnly(expectedContainerStyle)
    }

    @Test
    fun `returnRetrievalAndRankingDebugInfo populates retrievalDebugInfoQueries`() {
        val response = retailerUser.inSession {
            homeFeedLayoutCompiler.getSDUIFilteredComponents(
                identifier = retailerUser.token.id,
                request = HomeFeedLayoutRequest(returnRetrievalAndRankingDebugInfo = true),
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                totalResults = HOME_FEED_RETRIEVAL_SIZE,
                requestId = REQUEST_ID,
            )
        }

        assertThat(response.retrievalDebugInfoQueries).containsExactly(
            RetrievalQuery(
                namedObjective = "test_objective",
                namedQuery = "test_query",
                rawQuery = "test raw query for homepage",
            ),
        )
    }

    @Test
    fun `second batch slices the session cache and records feed-absolute positions with no title`() {
        val firstResponse = getFilteredComponents(pageNumber = 1)

        val response = getFilteredComponents(pageNumber = 2)

        assertThat(response.aboveFilterBarLayoutComponents).isNull()
        val gridComponents = response.layoutComponents!!.components
        assertThat(gridComponents).hasSize(PAGE_SIZE)
        assertThat(gridComponents.map { it.isRequiredForInteractivity }).containsOnly(false)
        assertThat(tokensOf(gridComponents))
            .doesNotContainAnyElementsOf(tokensOf(firstResponse.layoutComponents!!.components))

        assertThat(impressionTester.getImpressionRequests()).hasSize(2)
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.position })
            .containsExactlyElementsOf((1..2 * PAGE_SIZE).toList())
        assertThat(productImpressions.map { it.requestId }).containsOnly(REQUEST_ID)
    }

    /**
     * Recorded tile positions are already absolute across the feed, and the warehouse re-derives
     * absolute position as `position + (page_number - 1) * page_size`, reading those two fields out
     * of this serialized request. A request that repeats pagination applies the page offset twice,
     * which is what broke app NDCG when the compiler took over the feed. Matching on `page` rather
     * than the field names keeps the assertion honest about the serializer's naming policy.
     */
    @Test
    fun `impression requests record no pagination so absolute position stays the feed rank`() {
        getFilteredComponents(pageNumber = 1)
        getFilteredComponents(pageNumber = 2)

        val recordedRequests = impressionTester.getImpressionRequests().map { it.request }
        assertThat(recordedRequests).hasSize(2)
        assertThat(recordedRequests).allSatisfy { assertThat(it).doesNotContainIgnoringCase("page") }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `renderable tiles map the grid immersion container style onto the tile layout`(
        isGridImmersionEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, isGridImmersionEnabled)

        val gridComponents = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        val expectedContentLayout = if (isGridImmersionEnabled) {
            RenderableProductTileLayout.ContentLayout.IMMERSIVE_VERTICAL
        } else {
            RenderableProductTileLayout.ContentLayout.VERTICAL
        }
        assertThat(gridComponents).hasSize(PAGE_SIZE)
        assertThat(renderableTilesOf(gridComponents).map { it.layout!!.contentLayout })
            .containsOnly(expectedContentLayout)
    }

    @Test
    fun `renderable media section carries every carousel image for multi-image tiles`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602, true)
        val imageUrlsByProductToken = seedMultiImageProducts()

        val gridComponents = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        assertThat(gridComponents).hasSize(PAGE_SIZE)
        assertThat(renderableTilesOf(gridComponents)).allSatisfy { renderableTile ->
            val content = renderableTile.media!!.content!!
            assertThat(content.items.mapNotNull { it.image?.url })
                .containsExactlyInAnyOrderElementsOf(
                    imageUrlsByProductToken.getValue(renderableTile.metadata!!.productToken!!),
                )
            with(content.responsiveConfig!!) {
                assertThat(mobileAndAbove!!.carousel!!.shouldLoop).isTrue()
                assertThat(mobileAndAbove!!.carousel!!.shouldShowDots).isTrue()
                assertThat(desktopAndAbove!!.singleItem).isNotNull()
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `component-level carousel assign and hint onView actions are unchanged by the renderable tile gate`(
        isRenderableTileEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, isRenderableTileEnabled)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602, true)
        seedMultiImageProducts()

        val gridComponents = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        assertThat(gridComponents).hasSize(PAGE_SIZE)
        val carouselAssignmentsPerTile = gridComponents.map { component ->
            component.onView.count { it.assignSetting?.settingName == MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name }
        }
        assertThat(carouselAssignmentsPerTile).containsExactlyElementsOf(oneOnFirstTileOnly())
        val milestonesPerTile = gridComponents.map { component ->
            component.onView.count { it.recordMilestone != null }
        }
        assertThat(milestonesPerTile).containsExactlyElementsOf(oneOnFirstTileOnly())
    }

    @Test
    fun `grid emits renderable product tiles and still records product impressions when the experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)

        val gridComponents = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        assertThat(gridComponents).hasSize(PAGE_SIZE)
        assertThat(gridComponents).allSatisfy { component ->
            val tile = component.tileWrapperComponent!!.tile!!
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.layout).isNotNull()
        }
        assertThat(renderableTokensOf(gridComponents))
            .containsExactlyInAnyOrderElementsOf(products.take(PAGE_SIZE).map { it.token.toString() })

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.position }).containsExactlyElementsOf((1..PAGE_SIZE).toList())
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyElementsOf(renderableTokensOf(gridComponents))
    }

    @Test
    fun `stores like yours banner renders in the first batch only and records the experiment assignment`() {
        seedStoresLikeYoursMatches(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val firstBatch = getFilteredComponents(pageNumber = 1).layoutComponents!!.components
        val secondBatch = getFilteredComponents(pageNumber = 2).layoutComponents!!.components

        val component = storesLikeYoursComponents(firstBatch).single()
        val banner = component.storesLikeYoursBannerComponent!!
        assertThat(banner.title).isEqualTo("Get inspired by what stores like yours are stocking")
        assertThat(banner.ctaLabel).isEqualTo("See more products")
        assertThat(banner.ctaOnClick.mapNotNull { it.navigate?.link }).hasSize(1)
        assertThat(banner.signalChips!!.label).isEqualTo("Based on store types with")
        assertThat(banner.signalChips!!.chips).hasSizeBetween(1, 4)
        assertThat(banner.tiles).hasSize(6)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(STORES_LIKE_YOURS_XP_261126.name)
        assertThat(storesLikeYoursComponents(secondBatch)).isEmpty()
    }

    @Test
    fun `stores like yours matched copy banner falls back to a headline without a store type`() {
        seedStoresLikeYoursMatches(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY)

        val firstBatch = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        val banner = storesLikeYoursComponents(firstBatch).single().storesLikeYoursBannerComponent!!
        assertThat(banner.title).isEqualTo("Get inspired by other retailers like you")
        assertThat(banner.matchedCopy!!.eyebrow).isEqualTo("We found a match!")
        assertThat(banner.signalChips).isNull()
        assertThat(banner.tiles).hasSize(6)
    }

    @Test
    fun `stores like yours control renders no banner and records the experiment assignment in the first batch only`() {
        seedStoresLikeYoursMatches(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)

        val firstBatch = getFilteredComponents(pageNumber = 1).layoutComponents!!.components
        val secondBatch = getFilteredComponents(pageNumber = 2).layoutComponents!!.components

        assertThat(storesLikeYoursComponents(firstBatch)).isEmpty()
        assertThat(storesLikeYoursControlComponents(firstBatch).single().onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(STORES_LIKE_YOURS_XP_261126.name)
        assertThat(storesLikeYoursControlComponents(secondBatch)).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(
        StoresLikeYoursArm::class,
        names = [
            "STORES_LIKE_YOURS_ARM_CONTROL",
            "STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS",
            "STORES_LIKE_YOURS_ARM_MATCHED_COPY",
        ],
    )
    fun `stores like yours drops the unit in every arm when too few products match`(arm: StoresLikeYoursArm) {
        seedStoresLikeYoursMatches(arm, numberOfProducts = 3)

        val firstBatch = getFilteredComponents(pageNumber = 1).layoutComponents!!.components

        assertThat(storesLikeYoursComponents(firstBatch)).isEmpty()
        assertThat(storesLikeYoursControlComponents(firstBatch)).isEmpty()
    }

    private fun seedStoresLikeYoursMatches(arm: StoresLikeYoursArm, numberOfProducts: Int = 8) {
        val websiteUrl = "https://www.stores-like-yours-test.com"
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        retailerUser = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = websiteUrl,
            numberOfProducts = numberOfProducts,
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, arm)
    }

    private fun storesLikeYoursControlComponents(components: List<Component>): List<Component> {
        return components.filter { it.loggingData?.componentName == "stores_like_yours_control_assignment" }
    }

    private fun storesLikeYoursComponents(components: List<Component>): List<Component> {
        return components.filter { it.storesLikeYoursBannerComponent != null }
    }

    private fun seedMultiImageProducts(): Map<String, List<String>> {
        searchServiceClient.clearRecommendedProducts()
        val brand = testSetupHelper.createBrand()
        val multiImageProducts = (1..PAGE_SIZE).map {
            testSetupHelper.createMultiImageCarouselProduct(brandToken = brand.token)
        }
        searchServiceClient.addRecommendedRpcProducts(
            multiImageProducts.mapIndexed { index, product ->
                RpcProductProto(
                    token = product.token.id,
                    productCandidateId = "multi_image_impression_$index",
                    isPromoted = false,
                )
            },
        )
        return multiImageProducts.associate { product ->
            product.token.toString() to product.images.mapNotNull { it.url }
        }
    }

    private fun oneOnFirstTileOnly(): List<Int> = listOf(1) + List(PAGE_SIZE - 1) { 0 }

    private fun tokensOf(components: List<Component>): List<String> {
        return components.map { it.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.token!! }
    }

    private fun renderableTilesOf(components: List<Component>): List<RenderableProductTile> {
        return components.map { it.tileWrapperComponent!!.tile!!.renderableProductTile!! }
    }

    private fun renderableTokensOf(components: List<Component>): List<String> {
        return renderableTilesOf(components).map { it.metadata!!.productToken!! }
    }

    @Test
    fun `renderable product tiles record the same product and badge impression rows as lean tiles`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, true)
        dataProviderTester.insertIntoDynamo(
            productBISignalsDynamoBackedDataProvider,
            keyToValue = products.associate {
                it.token to ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry(isTrending = true)
            },
        )

        getFilteredComponents(pageNumber = 1)
        val controlProductImpressions = impressionTester.getProductImpressions()
        val controlBadgeImpressions = impressionTester.getBadgeImpressions()
        impressionTester.clear()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        getFilteredComponents(pageNumber = 1)

        assertThat(controlBadgeImpressions).isNotEmpty()
        assertThat(impressionTester.getProductImpressions())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields(
                "createdAt",
                "rootDataFetchId",
                "originatingDataFetchId",
                "originatingDataFetchV2Id",
                "postSlottingCandidateSetId",
            )
            .containsExactlyElementsOf(controlProductImpressions)
        assertThat(impressionTester.getBadgeImpressions())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("createdAt")
            .containsExactlyInAnyOrderElementsOf(controlBadgeImpressions)
    }

    private fun getFilteredComponents(pageNumber: Int): GetSDUIFilteredComponentsResponse {
        return retailerUser.inSession {
            homeFeedLayoutCompiler.getSDUIFilteredComponents(
                identifier = retailerUser.token.id,
                request = HomeFeedLayoutRequest(),
                pageNumber = pageNumber,
                pageSize = PAGE_SIZE,
                totalResults = HOME_FEED_RETRIEVAL_SIZE,
                requestId = REQUEST_ID,
            )
        }
    }
}
