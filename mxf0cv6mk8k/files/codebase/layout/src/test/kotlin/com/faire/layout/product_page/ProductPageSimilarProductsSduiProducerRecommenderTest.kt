package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_SIMILAR_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.gridCopy
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GridComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.PRODUCT_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.VERTICALLY_EXPANDABLE_PRODUCT_GRID
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.MobileBrandRefinementSetting.MOBILE_BRAND_REFINEMENT_PDP_261118
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val COMPONENT_NAME = "web$PDP_SIMILAR_PRODUCTS"
private const val GRID_TITLE = "layout.api.product.similar-products.shopping-loop.title"
private const val ROOT_IMPRESSION_ID = "parent-impression-id"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "similar_products_candidate_set"
private const val EXPLANATION_KEY = "layout.api.product.similar-products.shopping-loop.explanation"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageSimilarProductsSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val similarProductsRecommendationService = mockk<ProductPageSimilarProductsRecommendationService>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val requestInformation = mockk<RequestInformation>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private var renderableGateReads = 0
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }
    private val gridSubtitleStyleResolver = mockk<ProductPageGridSubtitleStyleResolver> {
        every { resolve(any()) } returns
            ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.PARAGRAPH, color = null)
    }

    private val recommender = ProductPageSimilarProductsSduiProducerRecommender(
        settings = settings,
        stringTranslator = stringTranslator,
        similarProductsRecommendationService = similarProductsRecommendationService,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
                settings = settings,
                sessionDataProvider = sessionDataProvider,
            ),
            requestInformationProvider = requestInformationProvider,
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        recommendationSubtitleResolver = recommendationSubtitleResolver,
        gridSubtitleStyleResolver = gridSubtitleStyleResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val productTokens = List(5) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

    init {
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { requestInformation.platformId } returns "web"
        every { requestInformation.isMobileApp } returns false
        every { sessionDataProvider.get() } returns retailerSession()
        every { stringTranslator.get(any()) } answers { firstArg() }
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602)
        } returns true
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns false
        every { settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_PDP_261118) } returns false
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } answers {
            renderableGateReads++
            resolvedAdaptor
        }
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(
                    productToken = firstArg<ProductTileData>().product?.token,
                ),
            )
        }
    }

    @Test
    fun `produces returns null when session data is not a retailer session`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null
        stubGrid()

        assertThat(recommender.produces(compilerContext(session = session))).isNull()
    }

    @Test
    fun `produces returns null when the shared service finds no grid`() {
        every { similarProductsRecommendationService.resolveGrid(any(), any()) } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces carries the shared service's products, candidate set, imagery guidance and assign-on-view settings`() {
        stubGrid()

        val data = recommender.produces(compilerContext()) as ProductPageSimilarProductsSduiData

        assertThat(data.recommenderClassName).isEqualTo("ProductPageSimilarProductsSduiProducerRecommender")
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.type).isEqualTo(ComponentType.VERTICALLY_EXPANDABLE_PRODUCT_GRID)
        assertThat(data.placement).isEqualTo(BOTTOM)
        assertThat(data.showVerticalImagery).isTrue()
        assertThat(data.settingsToAssignOnClientView).containsExactly("ads_setting")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
        assertThat(data.recoveryKeys.map { it.postSlottingCandidateSetId }).containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        assertThat(recommender.convert(compilerContext(), gridData(), TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in an expandable GridComponent with the product-page web chrome`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single()

        val grid = component.gridComponent!!
        assertThat(component.gridCopy()["title"]).isEqualTo(GRID_TITLE)
        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(grid.tiles).hasSize(productTokens.size)
        assertThat(grid.truncationBehaviour?.expand?.collapsedMaxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.expand?.collapsedMaxRows).isEqualTo(4)
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(mobileAndAbove).isEqualTo(2)
            assertThat(tabletAndAbove).isEqualTo(4)
            assertThat(desktopAndAbove).isEqualTo(5)
            assertThat(xLargeAndAbove).isNull()
        }
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert bumps the xLarge column count under the PDP redesign`() {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns true
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.gridComponent!!.columnLayout!!.fixed!!.responsiveNumColumns!!.xLargeAndAbove)
            .isEqualTo(6)
    }

    @Test
    fun `convert lays the grid out as two then four then five columns on the mobile app`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            gridData(products),
            batchRecovering(products),
        ).single()

        with(component.gridComponent!!.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(mobileAndAbove).isEqualTo(2)
            assertThat(tabletAndAbove).isEqualTo(4)
            assertThat(desktopAndAbove).isEqualTo(5)
            assertThat(xLargeAndAbove).isNull()
        }
        assertThat(component.style?.horizontalSpacing).isEqualTo(Spacing.R)
        assertThat(component.style?.bottomSpacing).isEqualTo(Spacing.S)
    }

    @Test
    fun `convert keeps the tertiary expand control on web without reading the refined PDP setting`() {
        every { settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_PDP_261118) } returns true
        stubUrlFactory()
        val products = products()

        val grid = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!

        assertThat(grid.expandVariants()).containsOnly(ButtonElement.ButtonVariant.TERTIARY)
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_PDP_261118) }
    }

    @Test
    fun `convert keeps the tertiary expand control on iOS while the refined PDP is off`() {
        every { requestInformation.isIosApp } returns true
        stubUrlFactory()
        val products = products()

        val grid = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!

        assertThat(grid.expandVariants()).containsOnly(ButtonElement.ButtonVariant.TERTIARY)
    }

    @Test
    fun `convert uses a secondary expand control on iOS with the refined PDP on`() {
        every { requestInformation.isIosApp } returns true
        every { settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_PDP_261118) } returns true
        stubUrlFactory()
        val products = products()

        val grid = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!

        assertThat(grid.expandVariants()).containsOnly(ButtonElement.ButtonVariant.SECONDARY)
    }

    @Test
    fun `convert keeps the tertiary expand control on Android while the refined PDP is off`() {
        every { requestInformation.isAndroidApp } returns true
        stubUrlFactory()
        val products = products()

        val grid = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!

        assertThat(grid.expandVariants()).containsOnly(ButtonElement.ButtonVariant.TERTIARY)
    }

    @Test
    fun `convert uses a secondary expand control on Android with the refined PDP on`() {
        every { requestInformation.isAndroidApp } returns true
        every { settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_PDP_261118) } returns true
        stubUrlFactory()
        val products = products()

        val grid = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!

        assertThat(grid.expandVariants()).containsOnly(ButtonElement.ButtonVariant.SECONDARY)
    }

    @Test
    fun `convert assigns the grid's on-view settings on the component container`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).containsExactly("ads_setting")
        assertThat(component.gridComponent!!.gridSubtitle).isNull()
        verify(exactly = 0) { gridSubtitleStyleResolver.resolve(any()) }
    }

    @Test
    fun `convert adds the explanation subtitle and assigns the experiment after the grid's on-view settings`() {
        stubUrlFactory()
        val products = products()
        val explanationAssign = Action(assignSetting = AssignSettingAction(settingName = "PDP_REC_SUBTITLES_261105"))
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            RecommendationSubtitle(text = secondArg<() -> String?>().invoke(), onView = listOf(explanationAssign))
        }

        val component = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.gridComponent!!.gridSubtitle)
            .isEqualTo(SDUITextFactory.createSDUIText(content = EXPLANATION_KEY, type = TextStyleType.PARAGRAPH))
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly("ads_setting", "PDP_REC_SUBTITLES_261105")
    }

    @Test
    fun `convert uses the subtitle style the resolver picks for the Slate carousel arm`() {
        stubUrlFactory()
        val products = products()
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            RecommendationSubtitle(text = secondArg<() -> String?>().invoke(), onView = listOf())
        }
        every { gridSubtitleStyleResolver.resolve(any()) } returns ProductPageGridSubtitleStyleResolver.Style(
            type = TextStyleType.LABEL,
            color = ColorTokenKey.CORE_TEXT_SECONDARY,
        )

        val component = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.gridComponent!!.gridSubtitle)
            .isEqualTo(
                SDUITextFactory.createSDUIText(
                    content = EXPLANATION_KEY,
                    type = TextStyleType.LABEL,
                    color = ColorTokenKey.CORE_TEXT_SECONDARY,
                ),
            )
    }

    @Test
    fun `convert enables the image carousel on multi-image tiles without the swipe hint`() {
        stubUrlFactory()
        val products = products()

        val tiles = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products, imageCount = 2),
        ).single().gridComponent!!.tiles

        assertThat(tiles.map { it.productWithBrandInfoTile!!.product!!.imageCarousel!!.mobileAndAbove!! })
            .allSatisfy { config ->
                assertThat(config.enabled).isTrue()
                assertThat(config.showHint).isFalse()
            }
        assertThat(
            tiles.first().onView.mapNotNull { it.assignSetting?.settingName },
        ).contains(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        assertThat(tiles.flatMap { it.onView }.mapNotNull { it.recordMilestone }).isEmpty()
    }

    @Test
    fun `convert backfills the find-similar root impression id on every tile`() {
        stubUrlFactory()
        val products = products()

        val tiles = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!.tiles

        assertThat(
            tiles.map { it.productWithBrandInfoTile!!.product!!.findSimilarProductsMetadata?.rootImpressionId },
        ).containsOnly(ROOT_IMPRESSION_ID)
    }

    @Test
    fun `convert keeps the find-similar root impression id on the renderable tile path`() {
        resolvedAdaptor = renderableTileAdaptor
        stubUrlFactory()
        val products = products()
        val adaptedTiles = mutableListOf<ProductTileData>()
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            adaptedTiles += firstArg<ProductTileData>()
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }

        val tiles = recommender.convert(
            compilerContext(),
            gridData(products),
            batchRecovering(products),
        ).single().gridComponent!!.tiles

        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(adaptedTiles.map { it.findSimilarProductsMetadata?.rootImpressionId })
            .containsOnly(ROOT_IMPRESSION_ID)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val products = products()
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            enrichedTiles(products, imageCount = 1).entries.reversed().associate { it.key to it.value }

        val tiles = recommender.convert(compilerContext(), gridData(products), batch)
            .single().gridComponent!!.tiles

        assertThat(tiles.mapNotNull { it.productWithBrandInfoTile?.product?.product?.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = products()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, gridData(products), batchRecovering(products)).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(VERTICALLY_EXPANDABLE_PRODUCT_GRID)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(PRODUCT_PAGE)
        assertThat(layoutElement.mainText).isEqualTo(GRID_TITLE)
        assertThat(layoutElement.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(layoutElement.showVerticalImagery).isTrue()
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementDataAssignSettingsOnClientView).containsExactly("ads_setting")
        assertThat(
            layoutElement.layoutElementData.map {
                it.leanProductWithBrandTile!!.product!!.findSimilarProductsMetadata?.rootImpressionId
            },
        ).containsOnly(ROOT_IMPRESSION_ID)
        assertThat(renderableGateReads).isEqualTo(0)
    }

    private fun stubGrid() {
        every {
            similarProductsRecommendationService.resolveGrid(
                context = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PRODUCTS_YOU_MIGHT_ALSO_LIKE,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns
            ProductPageSimilarProductsRecommendationService.Grid(
                rpcProducts = productTokens.map { ProductForEnrichment(token = it) }.map { it.toProto() },
                showVerticalImagery = true,
                settingsToAssignOnClientView = listOf("ads_setting"),
                postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
            )
    }

    private fun GridComponent.expandVariants(): List<ButtonElement.ButtonVariant?> = listOf(
        truncationBehaviour?.expand?.variant,
        responsiveTruncationBehaviour?.tabletAndAbove?.expand?.variant,
        responsiveTruncationBehaviour?.mobileAndAbove?.expand?.variant,
    )

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun products(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun gridData(
        recoveryKeys: List<ProductForEnrichment> = products(),
    ): ProductPageSimilarProductsSduiData = ProductPageSimilarProductsSduiData(
        recommenderClassName = "ProductPageSimilarProductsSduiProducerRecommender",
        platformId = "web",
        recoveryKeys = recoveryKeys,
        showVerticalImagery = true,
        settingsToAssignOnClientView = listOf("ads_setting"),
    )

    private fun batchRecovering(
        products: List<ProductForEnrichment>,
        imageCount: Int = 1,
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns enrichedTiles(products, imageCount)
        return batch
    }

    private fun enrichedTiles(
        products: List<ProductForEnrichment>,
        imageCount: Int,
    ): Map<ProductForEnrichment, EnrichedProductTile> = products.associateWith { product ->
        EnrichedProductTile(
            productTile = ProductTileData(
                product = ProductTileData.Product(token = product.token.id, brandToken = brand.token),
                images = List(imageCount) { ProductTileData.Image(token = "i_${product.token}_$it") },
                findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
            ),
            brand = brand,
            quickAddProductTile = null,
        )
    }

    private fun compilerContext(
        session: SessionData = retailerSession(),
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): UnimplementedLayoutCompilerContext {
        val requestInfo = requestInformation
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = requestInfo
        }.apply {
            setRequestId("test-request")
            setDisplayPage(PRODUCT_PAGE)
            setPlatform(platform)
            setIdentifier(currentProductToken.id)
            withParentImpressionId(ROOT_IMPRESSION_ID)
        }
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }
}
