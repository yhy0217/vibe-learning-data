package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_BRAND_REVIEW_COUNT_ON_SEARCH_TILES_261126
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUIComponentHelpersRenderableCarouselTest {

    private val mockNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val mockStringTranslator = mockk<StringTranslator>(relaxed = true)
    private val mockRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockUrlFactory = mockk<UrlFactory>()
    private val mockEnv = mockk<Env>()
    private val mockSettings = mockk<Settings>(relaxed = true)
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockRetailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true)
    private val mockFindSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true)
    private val mockRenderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>(relaxed = true)
    private val mockRenderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private lateinit var helper: SearchPageSDUIComponentHelpers

    @BeforeEach
    fun setUp() {
        val mockRequestInfo = mockk<RequestInformation>()
        every { mockRequestInfo.isMobileApp } returns true
        every { mockRequestInformationProvider.getIfInScope() } returns mockRequestInfo

        val retailerSession = mockk<RetailerSessionData>(relaxed = true)
        every { retailerSession.retailerToken } returns "r_test".toToken<RETAILER>()
        every { mockSessionDataProvider.get() } returns retailerSession

        stubSearchRenderableTileEnabled(true)
        stubBrandReviewCountOnSearchEnabled(false)

        every { mockUrlFactory.productPage(any(), any()) } returns "https://faire.com/product/test".toHttpUrl()

        mockkObject(ComponentContainerDefinitionConverter)
        every { ComponentContainerDefinitionConverter.getComponentContainerDefinition(any()) } returns null

        every { mockFindSimilarTilePostProcessor.applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }

        helper = SearchPageSDUIComponentHelpers(
            sduiNavigationLinkResolver = mockNavigationLinkResolver,
            stringTranslator = mockStringTranslator,
            requestInformationProvider = mockRequestInformationProvider,
            settings = mockSettings,
            sessionDataProvider = mockSessionDataProvider,
            headerCommunityComponentResolver = mockk(relaxed = true),
            findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            renderableTileAdaptorResolver = mockRenderableTileAdaptorResolver,
            productTileComponentsBuilder = ProductTileComponentsBuilder(
                sduiNavigationLinkResolver = mockNavigationLinkResolver,
                requestInformationProvider = mockRequestInformationProvider,
                env = mockEnv,
                sessionDataProvider = mockSessionDataProvider,
                retailerMilestoneDataLoader = mockRetailerMilestoneDataLoader,
                findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            ),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `renderable path applies carousel config to lean tiles reaching the adaptor`() {
        val capturedProductTiles = captureAdaptedLeanTiles()
        val brandToken = "br_test".toToken<BRAND>()
        val tiles = listOf(
            createLeanProductTile("p_1", brandToken, imageCount = 2),
            createLeanProductTile("p_2", brandToken, imageCount = 2),
        )

        buildComponents(tiles, mapOf(brandToken to createBrand(brandToken)))

        assertThat(capturedProductTiles).hasSize(2)
        for (leanTile in capturedProductTiles) {
            val mobileConfig = leanTile.imageCarouselConfig!!.mobileAndAbove!!
            assertThat(mobileConfig.enabled).isTrue()
            assertThat(mobileConfig.loop).isTrue()
            assertThat(mobileConfig.dots).isTrue()
            assertThat(leanTile.imageCarouselConfig!!.desktopAndAbove!!.enabled).isFalse()
        }
        assertThat(capturedProductTiles[0].imageCarouselConfig!!.mobileAndAbove!!.showHint).isTrue()
        assertThat(capturedProductTiles[1].imageCarouselConfig!!.mobileAndAbove!!.showHint).isFalse()
    }

    @Test
    fun `renderable path targets the carousel hint at the first visible tile after filtering`() {
        val capturedProductTiles = captureAdaptedLeanTiles()
        val brandToken = "br_real".toToken<BRAND>()
        val missingBrandToken = "br_missing".toToken<BRAND>()
        val tiles = listOf(
            createLeanProductTile("p_1", missingBrandToken, imageCount = 2),
            createLeanProductTile("p_2", brandToken, imageCount = 2),
            createLeanProductTile("p_3", brandToken, imageCount = 2),
        )

        buildComponents(tiles, mapOf(brandToken to createBrand(brandToken)))

        assertThat(capturedProductTiles.map { it.product!!.token }).containsExactly("p_2", "p_3")
        assertThat(capturedProductTiles[0].imageCarouselConfig!!.mobileAndAbove!!.showHint).isTrue()
        assertThat(capturedProductTiles[1].imageCarouselConfig!!.mobileAndAbove!!.showHint).isFalse()
    }

    @Test
    fun `renderable path does not enable carousel when setting is off`() {
        val capturedProductTiles = captureAdaptedLeanTiles()
        val brandToken = "br_test".toToken<BRAND>()
        val tiles = listOf(
            createLeanProductTile("p_1", brandToken, imageCount = 2),
            createLeanProductTile("p_2", brandToken, imageCount = 2),
        )

        buildComponents(tiles, mapOf(brandToken to createBrand(brandToken)), isImageCarouselEnabled = false)

        assertThat(capturedProductTiles).hasSize(2)
        for (leanTile in capturedProductTiles) {
            assertThat(leanTile.imageCarouselConfig).isNull()
        }
    }

    @Test
    fun `irrelevance treatment carousel hides find similar on legacy tiles when search toggle is off`() {
        stubSearchRenderableTileEnabled(false)
        val brandToken = "br_test".toToken<BRAND>()
        val tile = createLeanProductTile("p_1", brandToken, imageCount = 1).copy(
            findSimilarProductsMetadata = FindSimilarProductsMetadata(),
        )

        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(tile),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "req",
            hideFindSimilarActions = true,
        )

        val productTile = component.carouselComponent!!.tiles.single().productTile
        assertThat(productTile).isNotNull()
        assertThat(productTile!!.product!!.findSimilarProductsMetadata).isNull()
    }

    @Test
    fun `irrelevance treatment carousel hides find similar on renderable tiles when search toggle is on`() {
        stubSearchRenderableTileEnabled(true)
        val capturedProductTiles = mutableListOf<ProductTileData>()
        val capturedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
        every {
            mockRenderableTileAdaptor.adapt(capture(capturedProductTiles), capture(capturedContexts))
        } returns RenderableProductTile()
        val brandToken = "br_test".toToken<BRAND>()
        val tile = createLeanProductTile("p_1", brandToken, imageCount = 1).copy(
            findSimilarProductsMetadata = FindSimilarProductsMetadata(),
        )

        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(tile),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "req",
            hideFindSimilarActions = true,
        )

        assertThat(component.carouselComponent!!.tiles.single().renderableProductTile).isNotNull()
        assertThat(capturedProductTiles.single().findSimilarProductsMetadata).isNull()
        with(capturedContexts.single()) {
            assertThat(showFavouriteOnlyWhenFavourited).isFalse()
            assertThat(enableSearchWebAtcButton).isFalse()
        }
    }

    @Test
    fun `web search ATC treatment passes enableSearchWebAtcButton on the adaptor context`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        stubWebClient()
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isTrue()
    }

    @Test
    fun `web search missions grid also enables the search web ATC button`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        stubWebClient()
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isTrue()
    }

    @Test
    fun `brand page grid does not enable the search web ATC button`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        stubWebClient()
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isFalse()
    }

    @Test
    fun `find similar grid does not enable the search web ATC button`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        stubWebClient()
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            container = ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PRIMARY_RESULTS,
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isFalse()
    }

    @Test
    fun `search carousel does not enable the search web ATC button`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        stubWebClient()
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()
        val tile = createLeanProductTile("p_1", brandToken, imageCount = 1)

        helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(tile),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "req",
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isFalse()
    }

    @Test
    fun `mobile search does not enable search web ATC button even when the setting is on`() {
        stubSearchRenderableTileEnabled(true)
        stubSearchWebAtcButtonEnabled(true)
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
        )

        assertThat(capturedContexts.single().enableSearchWebAtcButton).isFalse()
    }

    @ParameterizedTest
    @EnumSource(
        value = ProductSurfaceContainer::class,
        names = [
            "SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS",
            "SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID",
            "SEARCH_PRODUCT_RESULTS_TOP_PICKS",
        ],
    )
    fun `search results grid containers request the brand review count when the search toggle is on`(
        container: ProductSurfaceContainer,
    ) {
        stubBrandReviewCountOnSearchEnabled(true)
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            container = container,
        )

        assertThat(capturedContexts.single().includeBrandReviewCount).isTrue()
    }

    @Test
    fun `search results grid does not request the brand review count when the search toggle is off`() {
        stubBrandReviewCountOnSearchEnabled(false)
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
        )

        assertThat(capturedContexts.single().includeBrandReviewCount).isFalse()
    }

    @ParameterizedTest
    @EnumSource(
        value = ProductSurfaceContainer::class,
        names = ["BRAND_PAGE_PRODUCTS", "FIND_SIMILAR_RESULTS_PRIMARY_RESULTS"],
    )
    fun `non search containers do not request the brand review count when the search toggle is on`(
        container: ProductSurfaceContainer,
    ) {
        stubBrandReviewCountOnSearchEnabled(true)
        val capturedContexts = captureAdaptorContexts()
        val brandToken = "br_test".toToken<BRAND>()

        buildComponents(
            tiles = listOf(createLeanProductTile("p_1", brandToken, imageCount = 1)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            container = container,
        )

        assertThat(capturedContexts.single().includeBrandReviewCount).isFalse()
    }

    @Test
    fun `irrelevant carousel keeps find similar on legacy tiles when search toggle is off`() {
        stubSearchRenderableTileEnabled(false)
        val brandToken = "br_test".toToken<BRAND>()
        val tile = createLeanProductTile("p_1", brandToken, imageCount = 1).copy(
            findSimilarProductsMetadata = FindSimilarProductsMetadata(),
        )

        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(tile),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "req",
            useTreatmentStyling = true,
        )

        val productTile = component.carouselComponent!!.tiles.single().productTile
        assertThat(productTile).isNotNull()
        assertThat(productTile!!.product!!.findSimilarProductsMetadata).isNotNull()
    }

    private fun stubWebClient() {
        val mockRequestInfo = mockk<RequestInformation>()
        every { mockRequestInfo.isMobileApp } returns false
        every { mockRequestInformationProvider.getIfInScope() } returns mockRequestInfo
    }

    private fun captureAdaptorContexts(): MutableList<RenderableProductTileAdaptorContext> {
        val capturedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
        every {
            mockRenderableTileAdaptor.adapt(any(), capture(capturedContexts))
        } returns RenderableProductTile()
        return capturedContexts
    }

    private fun stubSearchRenderableTileEnabled(isEnabled: Boolean) {
        every {
            mockRenderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                any(),
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708,
            )
        } returns mockRenderableTileAdaptor.takeIf { isEnabled }
    }

    private fun stubBrandReviewCountOnSearchEnabled(isEnabled: Boolean) {
        every {
            mockSettings.get(
                any<RetailerSessionData>(),
                ENABLE_BRAND_REVIEW_COUNT_ON_SEARCH_TILES_261126,
            )
        } returns isEnabled
    }

    private fun stubSearchWebAtcButtonEnabled(isEnabled: Boolean = false) {
        every {
            mockSettings.get(
                any<RetailerSessionData>(),
                ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925,
            )
        } returns isEnabled
    }

    private fun captureAdaptedLeanTiles(): List<ProductTileData> {
        val captured = mutableListOf<ProductTileData>()
        every { mockRenderableTileAdaptor.adapt(any(), any()) } answers {
            captured.add(firstArg<ProductTileData>())
            null
        }
        return captured
    }

    private fun buildComponents(
        tiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        isImageCarouselEnabled: Boolean = true,
        container: ProductSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
    ) {
        helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = brandsByToken,
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = container,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = isImageCarouselEnabled,
        )
    }

    private fun createLeanProductTile(
        productToken: String,
        brandToken: Token<BRAND>,
        imageCount: Int,
    ): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = productToken,
                name = "Test Product",
                brandToken = brandToken.id,
            ),
            bestImage = Image(url = "https://cdn.faire.com/test.jpg", width = 100, height = 100),
            images = (1..imageCount).map { Image(url = "https://cdn.faire.com/img_${productToken}_$it.jpg") },
        )
    }

    private fun createBrand(brandToken: Token<BRAND>): LeanProductTile.Brand {
        return LeanProductTile.Brand(token = brandToken.id, name = "Test Brand")
    }
}
