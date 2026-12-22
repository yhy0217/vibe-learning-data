package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 3

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeaProductGridSduiProducerRecommenderTest {
    private val thematicIdeasSduiRecommendationService = mockk<ThematicIdeasSduiRecommendationService>()
    private val productGridBuilder = mockk<RecommenderProductGridBuilder>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver> {
        every { getRetailerSettingRenderableTileAdaptorOrNull(any(), any()) } returns null
    }
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val ideaToken: Token<THEMATIC_IDEA> = Token.generate()
    private val context = mockk<LayoutCompilerContext>()

    private val recommender = ThematicIdeaProductGridSduiProducerRecommender(
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        productGridBuilder = productGridBuilder,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val recommenderWithRealGridBuilder = ThematicIdeaProductGridSduiProducerRecommender(
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
            ),
            requestInformationProvider = requestInformationProvider,
        ),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    @BeforeEach
    fun setUp() {
        every { context.retailerTokenOptional } returns retailerToken
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = ideaToken.id)
        every { context.requestId } returns "test-request"
        every { context.platform } returns LayoutElement.Platform.WEB
        every { context.layoutCompiler } returns null
        every { context.sessionData } returns retailerSession()
    }

    @Test
    fun `produces returns null when there is no retailer token`() {
        every { context.retailerTokenOptional } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the request is not a thematic idea page request`() {
        every { context.request } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the request has no idea token`() {
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the idea token is not a valid thematic idea token`() {
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = "not-a-token")

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the idea does not exist`() {
        every { thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the idea has no products`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken)
        } returns idea(productTokens = listOf())

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns the click event name and recovery keys`() {
        val productTokens = listOf(Token.generate<PRODUCT>(), Token.generate<PRODUCT>())
        val theIdea = idea(productTokens = productTokens)
        every { thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken) } returns theIdea

        val updated = recommender.produces(context) as? ThematicIdeaProductGridSduiData

        assertThat(updated).isNotNull()
        assertThat(updated!!.onClickEventName).isEqualTo(THEMATIC_IDEA_PAGE_PRODUCT_GRID)
        assertThat(updated.recoveryKeys).containsExactlyElementsOf(
            productTokens.map { ProductForEnrichment(token = it) },
        )
    }

    @Test
    fun `max tile override lets the grid show more than the default element limit`() {
        assertThat(recommender.getMaxTileOverride()).isEqualTo(60)
    }

    @Test
    fun `convert returns empty when the grid builder recovers no tiles`() {
        val data = data()
        stubGridBuilder(data, listOf())

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).isEmpty()
    }

    @Test
    fun `convert returns the grid builder's tiles`() {
        val data = data()
        val gridComponent = Component()
        stubGridBuilder(data, listOf(gridComponent))

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(gridComponent)
    }

    @Test
    fun `convert uses no extra vertical spacing around the grid on mobile app`() {
        every { context.platform } returns LayoutElement.Platform.APP
        val data = data()
        val gridComponent = Component()
        every {
            productGridBuilder.buildStandardProductGrid(
                context = context,
                data = data,
                batch = any(),
                title = null,
                componentName = THEMATIC_IDEA_PAGE_PRODUCT_GRID,
                componentContainerData = any(),
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                        topSpacing = Spacing.SPACING_NONE,
                        bottomSpacing = Spacing.SPACING_NONE,
                    ),
                    horizontalSpacing = ThematicIdeaPageContainerStyleResolver.horizontalSpacing(true),
                    contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(true),
                ),
                columnSpacingOverride = Spacing.XS,
                rowSpacingOverride = Spacing.L,
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
            )
        } returns listOf(gridComponent)

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(gridComponent)
    }

    @Test
    fun `convert adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)

        val grid = convertGridWithRealGridBuilder()

        assertThat(grid.tiles).hasSize(PRODUCT_COUNT).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert keeps legacy product tiles when the rest of SDUI gate is off`() {
        val grid = convertGridWithRealGridBuilder()

        assertThat(grid.tiles).hasSize(PRODUCT_COUNT).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile?.product ?: tile.productTile?.product).isNotNull()
        }
    }

    private fun convertGridWithRealGridBuilder(): GridComponent {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val products = List(PRODUCT_COUNT) { ProductForEnrichment(token = Token.generate<PRODUCT>()) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        val data = ThematicIdeaProductGridSduiData(
            recommenderClassName = recommenderWithRealGridBuilder.getRecommenderClassName(),
            onClickEventName = THEMATIC_IDEA_PAGE_PRODUCT_GRID,
            recoveryKeys = products,
        )

        return recommenderWithRealGridBuilder.convert(context = compilerContext(), data = data, batch = batch)
            .single()
            .gridComponent!!
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val sessionRetailerToken = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = retailerSession()
            override val retailerTokenOptional = sessionRetailerToken

            init {
                setRequest(ThematicIdeaPageLayoutRequest(ideaToken = ideaToken.id))
                setRequestId("test-request")
            }
        }
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun stubGridBuilder(data: ThematicIdeaProductGridSduiData, result: List<Component>) {
        every {
            productGridBuilder.buildStandardProductGrid(
                context = context,
                data = data,
                batch = any(),
                title = null,
                componentName = THEMATIC_IDEA_PAGE_PRODUCT_GRID,
                componentContainerData = any(),
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                        responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
                        responsiveBottomSpacing = ResponsiveSpacing(
                            mobileAndAbove = Spacing.SPACING_NONE,
                            desktopAndAbove = Spacing.R,
                        ),
                    ),
                    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                        ResponsiveSpacing(
                            mobileAndAbove = Spacing.R,
                            tabletAndAbove = Spacing.XXL,
                            desktopAndAbove = Spacing.XXL,
                        ),
                    ),
                    contentWidth = ContentWidth.DESKTOP_XLARGE,
                ),
                columnSpacingOverride = Spacing.XS,
                rowSpacingOverride = Spacing.L,
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
            )
        } returns result
    }

    private fun idea(productTokens: List<Token<PRODUCT>>): ThematicIdeaData = ThematicIdeaData(
        token = ideaToken,
        retailerToken = retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = productTokens,
        rank = 1,
    )

    private fun data(): ThematicIdeaProductGridSduiData = ThematicIdeaProductGridSduiData(
        onClickEventName = THEMATIC_IDEA_PAGE_PRODUCT_GRID,
        recoveryKeys = listOf(ProductForEnrichment(token = Token.generate<PRODUCT>())),
    )
}
