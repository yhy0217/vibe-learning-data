package com.faire.layout.see_more.recommenders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.SEE_MORE_RECENTLY_VIEWED
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.RecentlyViewedProductsSduiDataV2
import com.faire.layout.homepage.RecentlyViewedRecommendationService
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class SeeMoreRecentlyViewedSduiProducerRecommenderTest {

    private val recentlyViewedRecommendationService = mockk<RecentlyViewedRecommendationService>()
    private val seeMoreLayoutRecommenderUtils = SeeMoreLayoutRecommenderUtils(
        maxNumberOfTokensInCarousel = 20,
        maxNumberOfTokensInSeeMorePage = 20,
        minNumberOfTokensInSeeMorePage = 5,
    )
    private val dynamoDataProvider = mockk<ComponentRecommenderDataDynamoProvider>()
    private val context = mockk<LayoutCompilerContext>()
    private val sessionData = mockk<SessionData>()
    private val tileResolver = mockk<RecommenderProductTileResolver>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val requestInformation = mockk<RequestInformation>()

    private val capturedVariants = mutableListOf<Tile.ProductTileVariant>()
    private val capturedTileRendering = mutableListOf<ProductTileRenderingSpec>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()

    private lateinit var recommender: SeeMoreRecentlyViewedSduiProducerRecommender

    @BeforeEach
    fun setUp() {
        recommender = SeeMoreRecentlyViewedSduiProducerRecommender(
            seeMoreProductGridBuilder = SeeMoreProductGridBuilder(
                productGridBuilder = testRecommenderProductGridBuilder(
                    tileResolver = tileResolver,
                    requestInformationProvider = requestInformationProvider,
                ),
                requestInformationProvider = requestInformationProvider,
                renderableTileAdaptorResolver = renderableTileAdaptorResolver,
            ),
            recentlyViewedRecommendationService = recentlyViewedRecommendationService,
            seeMoreLayoutRecommenderUtils = seeMoreLayoutRecommenderUtils,
            dynamoDataProvider = dynamoDataProvider,
            stringTranslator = mockk(relaxed = true),
        )

        every { context.sessionData } returns sessionData
        every { context.retailerToken } returns retailerToken
        every { context.identifier } returns "r_test"
        every { context.secondaryIdentifier } returns null
        every { context.platform } returns null
        every { context.requestId } returns null
        every { context.isMultiUserRetailer } returns false
        every { context.displayPage } returns LayoutElement.DisplayPage.SEE_MORE_PAGE
        every { context.layoutCompiler } returns null
        every { sessionData.retailerToken } returns retailerToken
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { requestInformation.isWeb } returns true
        every { requestInformation.isMobileApp } returns false
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns null
        every {
            tileResolver.resolveProductTiles(
                context = any(),
                data = any(),
                batch = any(),
                variant = capture(capturedVariants),
                viewOnTheWeb = any(),
                skipTileOnMissingBrand = any(),
                tileRendering = capture(capturedTileRendering),
                containerStyle = any(),
            )
        } returns listOf(Tile())
    }

    private fun sduiDynamoData(tokens: List<String>): RecentlyViewedProductsSduiDataV2 = RecentlyViewedProductsSduiDataV2(
        recommenderClassName = "RecentlyViewedProductsSduiRecommenderV2",
        onClickEventName = "recently_visited_products_jump_back_in",
        recoveryKeys = tokens.map { ProductForEnrichment(token = it.toToken()) },
    )

    @Test
    fun `no parent dynamo element returns null`() {
        every { dynamoDataProvider.list(any(), any(), any(), any()) } returns listOf()

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `resolveCarousel returns null returns null`() {
        every { dynamoDataProvider.list(any(), any(), any(), any()) } returns listOf(sduiDynamoData(listOf("p1", "p2", "p3", "p4", "p5")))
        every { recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any()) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `fewer than min tokens returns null`() {
        val tokens = listOf("p1", "p2", "p3", "p4")
        every { dynamoDataProvider.list(any(), any(), any(), any()) } returns listOf(sduiDynamoData(tokens))
        every {
            recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns RecentlyViewedRecommendationService.Carousel(tokens)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `returns SeeMoreSduiData with correct tokens and event name`() {
        val tokens = listOf("p1", "p2", "p3", "p4", "p5", "p6")
        every { dynamoDataProvider.list(any(), any(), any(), any()) } returns listOf(sduiDynamoData(tokens))
        every {
            recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns RecentlyViewedRecommendationService.Carousel(tokens)

        val result = recommender.produces(context) as? SeeMoreSduiData

        assertThat(result).isNotNull()
        assertThat(result!!.onClickEventName).isEqualTo(SEE_MORE_RECENTLY_VIEWED)
        assertThat(result.recoveryKeys.map { it.token }).containsExactlyElementsOf(tokens.map { it.toToken() })
    }

    @Test
    fun `convert - renderable tile gate off - tiles keep the legacy shape`() {
        convertToComponent()

        assertThat(capturedTileRendering.single().renderableTileAdaptor).isNull()
    }

    @Test
    fun `convert - renderable tile gate on - the adaptor is handed to the tile builder`() {
        enableRenderableTile()

        convertToComponent()

        assertThat(capturedTileRendering.single().renderableTileAdaptor).isSameAs(renderableTileAdaptor)
    }

    @Test
    fun `convert - renderable tile gate on - the grid discovery variant reaches the adaptor`() {
        enableRenderableTile()

        convertToComponent()

        assertThat(capturedVariants.single()).isEqualTo(DISCOVERY_TILE)
    }

    @Test
    fun `convert - renderable tile gate leaves the grid chrome untouched`() {
        val legacyComponent = convertToComponent()

        enableRenderableTile()
        val renderableComponent = convertToComponent()

        assertThat(renderableComponent.gridComponent).isEqualTo(legacyComponent.gridComponent)
        assertThat(renderableComponent.style).isEqualTo(legacyComponent.style)
        assertThat(renderableComponent.loggingData).isEqualTo(legacyComponent.loggingData)
    }

    private fun convertToComponent(): Component = recommender.convert(
        context = context,
        data = SeeMoreSduiData(
            recommenderClassName = "SeeMoreRecentlyViewedSduiProducerRecommender",
            onClickEventName = SEE_MORE_RECENTLY_VIEWED,
            recoveryKeys = listOf("p1", "p2", "p3").map { ProductForEnrichment(token = it.toToken()) },
        ),
        batch = mockk<TileBatch>(),
    ).single()

    private fun enableRenderableTile() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns renderableTileAdaptor
    }
}
