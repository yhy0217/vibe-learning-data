package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.brand_page.BrandPageGridImpressionPath.FILTERED_COMPONENTS
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val GRID_SETTING = "GRID_SETTING"
private const val FIRST_IMPRESSION_ID = "impression-1"
private const val SECOND_IMPRESSION_ID = "impression-2"
private val FIRST_RETRIEVAL_SOURCES = RetrievalSourcesInfoPerProduct(
    selectedSource = RetrievalSourceInfo(namedQuery = "PRIMARY_RELEVANCE_QUERY", rank = 1),
)
private val SECOND_RETRIEVAL_SOURCES = RetrievalSourcesInfoPerProduct(
    selectedSource = RetrievalSourceInfo(namedQuery = "SKU_RELEVANCE_QUERY", rank = 2),
)
private val FIRST_RANKING = RankingCandidateDebugInfo(
    steps = listOf(RankingCandidateDebugStepInfo(name = "MODEL", positionAfterStep = 0, scoreAfterStep = 0.9)),
)
private val SECOND_RANKING = RankingCandidateDebugInfo(
    steps = listOf(RankingCandidateDebugStepInfo(name = "MODEL", positionAfterStep = 1, scoreAfterStep = 0.4)),
)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedGridRecommenderTest {
    private val brandPageGridTileComponentsBuilder = mockk<BrandPageGridTileComponentsBuilder>()
    private val productTileContainerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val recommender = BrandPageFeedGridRecommender(
        brandPageGridTileComponentsBuilder = brandPageGridTileComponentsBuilder,
        productTileContainerStyleApplier = productTileContainerStyleApplier,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        impressionsRecorder = impressionsRecorder,
    )

    private val brandToken = Token.generate<BRAND>()
    private val firstProductToken = Token.generate<PRODUCT>()
    private val secondProductToken = Token.generate<PRODUCT>()

    @Test
    @Requirement("BPIS-29")
    fun `requests compiler tiles for the graph-produced search result in search order without searching again`() {
        every { impressionsRecorder.generateImpressionId() } returnsMany listOf(
            FIRST_IMPRESSION_ID,
            SECOND_IMPRESSION_ID,
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(firstProductToken, secondProductToken),
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = 60L,
                pageCount = 1L,
                totalResults = 2L,
            ),
            requestId = "req",
            settingsToAssignOnGridView = setOf(GRID_SETTING),
        )

        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null

        val produced = recommender.produces(
            context = context,
            searchResponse = searchResponse,
            isImageCarouselEnabled = true,
            pageSize = 60L,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
        )

        assertThat(produced).isEqualTo(
            BrandPageFeedGridData(
                recommenderClassName = "BrandPageFeedGridRecommender",
                recoveryKeys = listOf(
                    ProductForEnrichment(token = firstProductToken, impressionId = FIRST_IMPRESSION_ID),
                    ProductForEnrichment(token = secondProductToken, impressionId = SECOND_IMPRESSION_ID),
                ),
                settingsToAssignOnGridView = setOf(GRID_SETTING),
                isImageCarouselEnabled = true,
                pageSize = 60L,
            ),
        )
    }

    @Test
    fun `adds the New tab XP to the settings assigned on the grid view`() {
        every { impressionsRecorder.generateImpressionId() } returns FIRST_IMPRESSION_ID
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(firstProductToken),
            paginationData = ResponsePaginationData(pageNumber = 1L, pageSize = 60L, pageCount = 1L, totalResults = 1L),
            requestId = "req",
            settingsToAssignOnGridView = setOf(GRID_SETTING),
        )
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null

        val produced = recommender.produces(
            context = context,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageSize = 60L,
            newArrivalsWindows = NewArrivalsWindowsDecision.TREATMENT,
        )

        assertThat((produced as BrandPageFeedGridData).settingsToAssignOnGridView)
            .containsExactlyInAnyOrder(GRID_SETTING, BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
    }

    @Test
    fun `tags every grid product with the search cached request id`() {
        every { impressionsRecorder.generateImpressionId() } returnsMany listOf(
            FIRST_IMPRESSION_ID,
            SECOND_IMPRESSION_ID,
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(firstProductToken, secondProductToken),
            paginationData = ResponsePaginationData(
                pageNumber = 2L,
                pageSize = 2L,
                pageCount = 2L,
                totalResults = 4L,
            ),
            requestId = "req",
            cachedRequestId = "page-1-req",
        )
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null

        val data = recommender.produces(
            context = context,
            searchResponse = searchResponse,
            isImageCarouselEnabled = true,
            pageSize = 2L,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
        ) as BrandPageFeedGridData

        assertThat(data.recoveryKeys.map { it.impressionId to it.cachedRequestId }).containsExactly(
            FIRST_IMPRESSION_ID to "page-1-req",
            SECOND_IMPRESSION_ID to "page-1-req",
        )
    }

    @Test
    fun `maps search debug rows to recovery keys by search order`() {
        every { impressionsRecorder.generateImpressionId() } returnsMany listOf(
            FIRST_IMPRESSION_ID,
            SECOND_IMPRESSION_ID,
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(firstProductToken, secondProductToken),
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = 60L,
                pageCount = 1L,
                totalResults = 2L,
            ),
            requestId = "req",
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(
                    orderedSourcesInfo = listOf(FIRST_RETRIEVAL_SOURCES, SECOND_RETRIEVAL_SOURCES),
                ),
                rankingDebugInfoForProducts = listOf(FIRST_RANKING, SECOND_RANKING),
            ),
        )
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null

        val produced = recommender.produces(
            context = context,
            searchResponse = searchResponse,
            isImageCarouselEnabled = true,
            pageSize = 60L,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
        ) as BrandPageFeedGridData

        assertThat(produced.retrievalAndRankingDebugInfoByImpressionId).isEqualTo(
            mapOf(
                FIRST_IMPRESSION_ID to RetrievalAndRankingDebugInfoPerProduct(
                    retrievalDebugInfo = FIRST_RETRIEVAL_SOURCES,
                    rankingDebugInfo = FIRST_RANKING,
                ),
                SECOND_IMPRESSION_ID to RetrievalAndRankingDebugInfoPerProduct(
                    retrievalDebugInfo = SECOND_RETRIEVAL_SOURCES,
                    rankingDebugInfo = SECOND_RANKING,
                ),
            ),
        )
    }

    @Test
    fun `stamps per-tile debug info onto recovered tiles by impression id`() {
        val firstKey = ProductForEnrichment(token = firstProductToken, impressionId = FIRST_IMPRESSION_ID)
        val secondKey = ProductForEnrichment(token = secondProductToken, impressionId = SECOND_IMPRESSION_ID)
        val secondDebugInfo = RetrievalAndRankingDebugInfoPerProduct(
            retrievalDebugInfo = SECOND_RETRIEVAL_SOURCES,
            rankingDebugInfo = SECOND_RANKING,
        )
        val data = BrandPageFeedGridData(
            recoveryKeys = listOf(firstKey, secondKey),
            retrievalAndRankingDebugInfoByImpressionId = mapOf(SECOND_IMPRESSION_ID to secondDebugInfo),
            settingsToAssignOnGridView = setOf(),
            isImageCarouselEnabled = false,
            pageSize = 60L,
        )
        val firstTile = leanProductTile(firstProductToken, FIRST_IMPRESSION_ID)
        val secondTile = leanProductTile(secondProductToken, SECOND_IMPRESSION_ID)
        val batch = tileBatch(mapOf(FIRST_IMPRESSION_ID to firstTile, SECOND_IMPRESSION_ID to secondTile))
        val context = contextWithFilterKeys(listOf())
        every { context.getEffectiveRecoveryKeys(data) } returns listOf(firstKey, secondKey)
        every { context.pageNumber } returns 1
        every { context.requestId } returns "req"
        every { context.requestInformation } returns mockk()
        every { context.sessionData } returns mockk()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        val expectedTiles = listOf(
            firstTile,
            secondTile.copy(retrievalAndRankingDebugInfo = secondDebugInfo),
        )
        val tileComponent = Component(
            loggingData = ComponentLoggingData(componentName = "BRAND_PAGE_PRODUCTS"),
            tileWrapperComponent = TileWrapperComponent(tile = Tile()),
        )
        every { productTileContainerStyleApplier.applyForGridSurface(expectedTiles) } returns expectedTiles
        every {
            brandPageGridTileComponentsBuilder.buildTiles(
                leanProductTiles = expectedTiles,
                brandsByToken = any(),
                settingsToAssignOnFirstProductView = any(),
                isImageCarouselEnabled = any(),
                pageNumber = any(),
                pageSize = any(),
                requestInformation = any(),
                sessionData = any(),
                urlFactory = any(),
                requestId = any(),
                surface = any(),
                clientSize = any(),
                impressionPath = any(),
            )
        } returns listOf(tileComponent)

        val converted = recommender.convert(context = context, data = data, batch = batch)

        assertThat(converted).containsExactly(tileComponent)
    }

    @Test
    fun `fetches tiles with the brand page grid rendering config for the selected filters`() {
        assertThat(recommender.badgeRenderingConfig(contextWithFilterKeys(listOf())))
            .isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID)
        assertThat(recommender.badgeRenderingConfig(contextWithFilterKeys(listOf(SearchFilterKeys.NEW_ARRIVALS_KEY))))
            .isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID_NEW_ARRIVALS_FOCUS)
        assertThat(recommender.badgeRenderingConfig(contextWithFilterKeys(listOf(SearchFilterKeys.BESTSELLERS_KEY))))
            .isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID_BESTSELLERS_FOCUS)
    }

    @Test
    fun `builds grid tiles from recovered compiler tiles in recovery-key order, linked with the brand page search`() {
        val firstKey = ProductForEnrichment(token = firstProductToken, impressionId = FIRST_IMPRESSION_ID)
        val secondKey = ProductForEnrichment(token = secondProductToken, impressionId = SECOND_IMPRESSION_ID)
        val data = BrandPageFeedGridData(
            recoveryKeys = listOf(firstKey, secondKey),
            settingsToAssignOnGridView = setOf(GRID_SETTING),
            isImageCarouselEnabled = true,
            pageSize = 60L,
        )
        val firstTile = leanProductTile(firstProductToken, FIRST_IMPRESSION_ID)
        val secondTile = leanProductTile(secondProductToken, SECOND_IMPRESSION_ID)
        val brand = LeanProductTile.Brand(token = brandToken.id)
        val batch = tileBatch(mapOf(SECOND_IMPRESSION_ID to secondTile, FIRST_IMPRESSION_ID to firstTile))
        val styledTiles = listOf(
            firstTile.copy(containerStyle = LeanProductTile.ContainerStyle.IMMERSIVE),
            secondTile.copy(containerStyle = LeanProductTile.ContainerStyle.IMMERSIVE),
        )
        val tileComponent = Component(
            loggingData = ComponentLoggingData(componentName = "BRAND_PAGE_PRODUCTS"),
            tileWrapperComponent = TileWrapperComponent(tile = Tile()),
        )
        val requestInformation = mockk<RequestInformation>()
        val sessionData = mockk<SessionData>()
        val context = contextWithFilterKeys(listOf("category:Home Decor"), query = "candles")
        every { context.getEffectiveRecoveryKeys(data) } returns listOf(firstKey, secondKey)
        every { context.pageNumber } returns 2
        every { context.requestId } returns "req"
        every { context.requestInformation } returns requestInformation
        every { context.sessionData } returns sessionData
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { productTileContainerStyleApplier.applyForGridSurface(listOf(firstTile, secondTile)) } returns styledTiles
        every {
            brandPageGridTileComponentsBuilder.buildTiles(
                leanProductTiles = styledTiles,
                brandsByToken = mapOf(brandToken to brand),
                settingsToAssignOnFirstProductView = setOf(GRID_SETTING),
                isImageCarouselEnabled = true,
                pageNumber = 2L,
                pageSize = 60L,
                requestInformation = requestInformation,
                sessionData = sessionData,
                urlFactory = urlFactory,
                requestId = "req",
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
                clientSize = null,
                impressionPath = FILTERED_COMPONENTS,
                brandPageSearchContext = BrandPageSearchContext(
                    query = "candles",
                    filterKeys = listOf("category:Home Decor"),
                ),
            )
        } returns listOf(tileComponent)

        val converted = recommender.convert(context = context, data = data, batch = batch)

        assertThat(converted).containsExactly(tileComponent)
    }

    private fun contextWithFilterKeys(filterKeys: List<String>, query: String? = null): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.request } returns GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = brandToken.id,
            query = query,
            filterKeys = filterKeys,
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
        )
        return context
    }

    private fun tileBatch(tilesByImpressionId: Map<String, LeanProductTile>): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = tilesByImpressionId,
            leanProductTileBrands = mapOf(brandToken.id to LeanProductTile.Brand(token = brandToken.id)),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }

    private fun leanProductTile(productToken: Token<PRODUCT>, impressionId: String): LeanProductTile {
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = productToken.id,
                brandToken = brandToken.id,
                impressionId = impressionId,
            ),
        )
    }
}
