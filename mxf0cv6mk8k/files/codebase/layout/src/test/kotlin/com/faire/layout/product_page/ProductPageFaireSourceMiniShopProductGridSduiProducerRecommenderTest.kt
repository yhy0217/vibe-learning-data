package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.recommendations.RankedFaireSourceProducts
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GridComponent
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection.ProductTileTag
import com.faire.settings.Settings
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopProductGridSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val faireSourceProductsService = mockk<FaireSourceProductsService>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    init {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every {
            settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810)
        } returns false
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
    }

    private val recommender = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
        faireSourceProductsService = faireSourceProductsService,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            requestInformationProvider = actionScopedRequestInformation,
        ),
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val faireSourceTag = ProductTileTag(
        body = "Faire Source",
        backgroundColor = ServerColor(slateColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY),
    )
    private val faireSourceTagData = ProductTileData.Tag(
        body = "Faire Source",
        backgroundColor = ProductTileData.Color.Slate(Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY),
    )

    @Test
    fun `config caps visible tiles at the maximum grid size`() {
        assertThat(recommender.config.maxTileOverride)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES)
    }

    @Test
    fun `update returns null when the retailer token is missing`() {
        assertThat(recommender.produces(newContext(retailerToken = null))).isNull()
    }

    @Test
    fun `update returns null when brand is missing from context`() {
        assertThat(recommender.produces(newContext(brandStatus = null))).isNull()
    }

    @Test
    fun `update returns null when identifier-based productToken is missing`() {
        assertThat(recommender.produces(newContext(productToken = null))).isNull()
    }

    @Test
    fun `update returns null when request is not a ProductPageLayoutRequest`() {
        assertThat(recommender.produces(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `update returns null when ProductPageLayoutRequest isSDUI is false`() {
        assertThat(recommender.produces(newContext(request = ProductPageLayoutRequest(isSDUI = false)))).isNull()
    }

    @Test
    fun `update returns null when the brand and retailer are not FBF-eligible`() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = any(),
                retailerToken = retailerToken,
            )
        } returns false

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `update returns null when the service returns no products`() {
        stubFbfEligibilityAllowed()
        every {
            faireSourceProductsService.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns RankedFaireSourceProducts(rpcProducts = listOf(), postSlottingCandidateSetId = null)

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `update returns updated data populated from the shared service`() {
        stubFbfEligibilityAllowed()
        every {
            faireSourceProductsService.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns RankedFaireSourceProducts(
            rpcProducts = productTokens.map { ProductForEnrichment(token = it) }.map { it.toProto() },
            postSlottingCandidateSetId = null,
        )

        val data = recommender.produces(newContext()) as ProductPageFaireSourceMiniShopProductGridUpdatedData
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `update tags products with the search candidate set`() {
        stubFbfEligibilityAllowed()
        val products = productTokens.mapIndexed { index, token ->
            ProductForEnrichment(token = token, impressionId = "candidate-$index")
        }
        every {
            faireSourceProductsService.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns RankedFaireSourceProducts(
            rpcProducts = products.map { it.toProto() },
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        val data = recommender.produces(newContext()) as ProductPageFaireSourceMiniShopProductGridUpdatedData

        assertThat(data.recoveryKeys).isEqualTo(
            products.map { it.copy(postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID) },
        )
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
        )

        assertThat(recommender.convert(newContext(), data, TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a web standard grid with logging and container spacing`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns true
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val component = recommender.convert(newContext(), data, batch).single()

        val grid = component.gridComponent!!
        assertThat(grid.tiles).hasSize(productTokens.size)
        // No title for this surface.
        assertThat(grid.gridTitle).isNull()
        assertThat(grid.truncationBehaviour)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.WEB_CLIP_TRUNCATION)
        assertThat(grid.responsiveTruncationBehaviour)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.RESPONSIVE_CLIP_TRUNCATION)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.mobileAndAbove).isEqualTo(2)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.tabletAndAbove).isEqualTo(4)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.desktopAndAbove).isEqualTo(5)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
        assertThat(component.loggingData?.componentName).isEqualTo("web_pdp_faire_source_mini_shop_product_grid")
        assertThat(component.style?.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, mobileAndAbove = Spacing.R),
        )
        assertThat(component.style?.responsiveBottomSpacing).isEqualTo(
            ResponsiveSpacing(tabletAndAbove = Spacing.L, mobileAndAbove = Spacing.R),
        )
    }

    @Test
    fun `convert keeps legacy tiles without find similar metadata when the evaluate experiment is off`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns true
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(
            products,
            tags = listOf(faireSourceTagData),
            findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
        )

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            val product = tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            assertThat(product?.findSimilarProductsMetadata).isNull()
            assertThat(product?.tags).containsExactly(faireSourceTag)
        }
    }

    @Test
    fun `convert emits renderable tiles keeping the Faire Source tag and no find similar action on web under the evaluate experiment`() {
        enableRenderableTiles()
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns true
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(
            products,
            tags = listOf(faireSourceTagData),
            findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
        )

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile!!.tags!!.tags).containsExactly(faireSourceTag)
            assertThat(tile.renderableProductTile!!.actions?.mediaOverlayBottomStart).isNull()
        }
    }

    @Test
    fun `convert emits renderable tiles on app under the evaluate experiment`() {
        enableRenderableTiles()
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isWeb } returns false
            every { isMobileApp } returns true
            every { platformId } returns "mobile"
        }
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products, findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata())

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.truncationBehaviour)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MOBILE_CLIP_TRUNCATION)
        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile!!.actions?.mediaOverlayBottomStart).isNull()
        }
    }

    @Test
    fun `convert uses web clip truncation when request information is null`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.truncationBehaviour)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.WEB_CLIP_TRUNCATION)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
    }

    @Test
    fun `convert uses five xLarge columns on web when PDP redesign is off even with 12 tiles`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val twelveProductTokens = List(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES) {
            Token.generate<PRODUCT>()
        }
        val products = twelveProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles).hasSize(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.LEGACY_MAXIMUM_RECOMMENDATION_TILES,
        )
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
    }

    @Test
    fun `convert uses six xLarge columns on web when PDP redesign is on`() {
        every {
            settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810)
        } returns true
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val twelveProductTokens = List(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES) {
            Token.generate<PRODUCT>()
        }
        val products = twelveProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles).hasSize(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
        )
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.XLARGE_AND_ABOVE_COLUMNS)
    }

    @Test
    fun `convert uses five xLarge columns on web when PDP redesign is on but fewer than 12 tiles are surfaced`() {
        every {
            settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810)
        } returns true
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val tenProductTokens = List(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.LEGACY_MAXIMUM_RECOMMENDATION_TILES,
        ) {
            Token.generate<PRODUCT>()
        }
        val products = tenProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles).hasSize(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.LEGACY_MAXIMUM_RECOMMENDATION_TILES,
        )
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
            .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
    }

    @Test
    fun `convert drops an incomplete last row so 7 resolved tiles render as one full 5-column row`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val sevenProductTokens = List(7) { Token.generate<PRODUCT>() }
        val products = sevenProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        with(grid) {
            assertThat(tiles).hasSize(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
            assertThat(columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove)
                .isEqualTo(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
        }
    }

    @Test
    fun `convert fills complete rows from resolved tiles when some recovery keys fail to hydrate`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        stubUrlFactory()
        val products = List(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.LEGACY_MAXIMUM_RECOMMENDATION_TILES,
        ) {
            ProductForEnrichment(token = Token.generate<PRODUCT>())
        }
        val batch = stubBatch(products.take(7))

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid = recommender.convert(newContext(), data, batch).single().gridComponent!!

        assertThat(grid.tiles).hasSize(ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.DESKTOP_AND_ABOVE_COLUMNS)
    }

    @Test
    fun `update keeps the full ranked list so later eligibility filtering can fill the grid`() {
        stubFbfEligibilityAllowed()
        val rankedProductTokens = List(
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES * 2,
        ) {
            Token.generate<PRODUCT>()
        }
        every {
            faireSourceProductsService.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns RankedFaireSourceProducts(
            rpcProducts = rankedProductTokens.map { ProductForEnrichment(token = it) }.map { it.toProto() },
            postSlottingCandidateSetId = null,
        )

        val data = recommender.produces(newContext()) as ProductPageFaireSourceMiniShopProductGridUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(rankedProductTokens)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val tilesByProduct = products.associateWith { enrichedTileFor(it) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            tilesByProduct.entries.reversed().associate { it.key to it.value }

        val data = ProductPageFaireSourceMiniShopProductGridUpdatedData(
            recommenderClassName = "ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender",
            recoveryKeys = products,
        )

        val grid: GridComponent = recommender.convert(newContext(), data, batch).single().gridComponent!!

        val renderedTokens = grid.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    private fun stubFbfEligibilityAllowed() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), any())
        } returns true
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun stubBatch(
        products: List<ProductForEnrichment>,
        tags: List<ProductTileData.Tag> = listOf(),
        findSimilarProductsMetadata: ProductTileData.FindSimilarProductsMetadata? = null,
    ): TileBatch {
        val tilesByProduct = products.associateWith { enrichedTileFor(it, tags, findSimilarProductsMetadata) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(any()) } answers {
            firstArg<List<ProductForEnrichment>>().mapNotNull { product ->
                tilesByProduct[product]?.let { product to it }
            }.toMap()
        }
        return batch
    }

    private fun enrichedTileFor(
        rpc: ProductForEnrichment,
        tags: List<ProductTileData.Tag> = listOf(),
        findSimilarProductsMetadata: ProductTileData.FindSimilarProductsMetadata? = null,
    ): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(
            product = ProductTileData.Product(token = rpc.token.id),
            tags = tags,
            findSimilarProductsMetadata = findSimilarProductsMetadata,
        ),
        brand = null,
        quickAddProductTile = null,
    )

    /**
     * Mirrors the shape [com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor] produces for
     * the fields this surface asserts on, so a leaked find-similar action or a dropped Faire Source tag is
     * visible in the adapted tile.
     */
    private fun enableRenderableTiles() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(any(), any()) } answers {
            val productTile = firstArg<ProductTileData>()
            val leanProductTile = productTile.toLeanProductTile()
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = productTile.product?.token),
                tags = RenderableProductTileTagsSection(tags = leanProductTile.tags),
                actions = RenderableProductTileActions(
                    mediaOverlayBottomStart = leanProductTile.findSimilarProductsMetadata?.let {
                        RenderableProductTileActions.BottomStartOverlay(findSimilar = it)
                    },
                ),
            )
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns adaptor
    }

    private fun newContext(
        brandStatus: FulfilledByFaireStatusType? = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        productToken: Token<PRODUCT>? = this.productToken,
        retailerToken: Token<RETAILER>? = this.retailerToken,
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String = "req-default",
    ): LayoutCompilerContext {
        every { sessionDataProvider.get() } returns (
            retailerToken?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData
            )
        val brand = brandStatus?.let { LayoutBrand(token = brandToken.id, fulfilledByFaireStatus = it) }
        val context = TestPdpLayoutCompilerContext(retailerToken)
        context.setBrand(brand)
        context.setRequest(request)
        if (productToken != null) {
            context.setIdentifier(productToken.id)
        }
        context.setRequestId(requestId)
        return context
    }

    private class TestPdpLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            retailerTokenOptional?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData

        override val retailer: LayoutRetailer? = retailerTokenOptional?.let { token ->
            LayoutRetailer(token = token.id)
        }
    }
}
