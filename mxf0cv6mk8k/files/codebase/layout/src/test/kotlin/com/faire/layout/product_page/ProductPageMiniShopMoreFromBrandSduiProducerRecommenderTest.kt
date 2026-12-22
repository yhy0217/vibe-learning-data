package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.GridComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Tile
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

private const val PDP_XLARGE_GRID_COLUMNS = 6
private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"

/**
 * Verifies that [ProductPageMiniShopMoreFromBrandSduiProducerRecommender] delegates its grid/same-brand-carousel
 * tradeoff to the shared [MiniShopMoreFromBrandGridFillResolver] in [finalAdjustment] and records the
 * prioritize-grid experiment assignment in [produces] (see [ProductPageMiniShopFinalAdjustmentTest], which
 * exhaustively covers the resolver's own logic). The resolver reads the grid tokens from
 * `allRecommenderData`, so every [finalAdjustment] case passes the grid's own data through it.
 *
 * [convert] is covered with [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] on and off, since the grid keeps
 * its own gate, plus the component-level xLarge column bump and the legacy `LayoutElement` branch that must stay
 * legacy regardless of the gate. [MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602] is covered against both tile shapes
 * because the carousel has to reach the tile before it is built for the renderable shape to carry it.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopMoreFromBrandSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val mockSettings = mockk<Settings>(relaxed = true)
    private val productPageLayoutHelper = mockk<ProductPageMiniShopLayoutHelper>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>(relaxed = true)
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>(relaxed = true)
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val tileProducts = List(3) { ProductForEnrichment(token = "p_tile_$it".toToken()) }
    private val adaptedProductTiles = mutableListOf<ProductTileData>()

    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()

    init {
        // The relaxed Settings mock cannot infer the generic return type, so every setting convert reads
        // needs an explicit default.
        every { mockSettings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns false
        every {
            mockSettings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602)
        } returns false
        every { requestInformationProvider.getIfInScope() } returns mockk(relaxed = true) {
            every { isWeb } returns true
            every { isMobileApp } returns false
            every { platformId } returns "web"
        }
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
        every { urlFactoryBuilderProvider.get().build(viewOnTheWeb = any()).productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private val recommender = ProductPageMiniShopMoreFromBrandSduiProducerRecommender(
        moreFromBrandGridProductsFetcher = testMoreFromBrandGridProductsFetcher(
            productPageLayoutHelper = productPageLayoutHelper,
            searchRecommendedProductsClient = searchRecommendedProductsClient,
            impressionsRecorder = impressionsRecorder,
            settings = mockSettings,
        ),
        shouldShowVerticalImageChecker = mockk(relaxed = true),
        settings = mockSettings,
        requestInformationProvider = requestInformationProvider,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
                settings = mockSettings,
                sessionDataProvider = mockk { every { get() } returns FakeRetailerSessionData(retailerToken) },
            ),
            requestInformationProvider = requestInformationProvider,
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        layoutPlanProvider = layoutPlanProvider,
    )

    @ParameterizedTest
    @EnumSource(MiniShopExposureCase::class)
    fun `modern and legacy grid conversion preserve exposure eligibility`(case: MiniShopExposureCase) {
        val data = moreFromBrandData(tileProducts, buyModeTreatment = case.treatment)
        val modern = recommender.convert(convertContext(), data, tileBatch()).single()
        val legacy = recommender.convert(convertContext().setConvertToLegacyLayoutElementComponents(true), data, TileBatch.EMPTY).single()
        val legacySettings = legacy.layoutElement!!.layoutElementDataAssignSettingsOnClientView

        assertThat(modern.onView.any { it.assignSetting?.settingName == PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name }).isEqualTo(case.exposed)
        assertThat(legacySettings.contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)).isEqualTo(case.exposed)
        assertThat(legacySettings).contains(MFB_SEARCH_MIGRATION_260707.name)
    }

    @Test
    fun `finalAdjustment drops grid when layout plan omits grid slot`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = false,
            showBrandHeader = true,
        )
        val data = moreFromBrandData(products(3))

        assertThat(recommender.finalAdjustment(makeContext(), data, listOf(data))).isNull()
    }

    @Test
    fun `finalAdjustment rewrites grid in plan order and preserves showVerticalImagery`() {
        val data = moreFromBrandData(products(3), showVerticalImagery = true)
        val allocated = data.recoveryKeys.takeLast(2).reversed().map { it.token }
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(MiniShopSlot.GRID to allocated),
            hasGrid = true,
            showBrandHeader = true,
        )

        val result = recommender.finalAdjustment(makeContext(), data, listOf(data))!!

        assertThat(result.onClickEventName).isEqualTo("web$PDP_MORE_FROM_MAKER")
        assertThat(result.recoveryKeys.map { it.token }).containsExactlyElementsOf(allocated)
        assertThat(result.showVerticalImagery).isTrue()
    }

    @Test
    fun `produces records the prioritize-grid experiment assignment when products are found`() {
        var recordedPrioritizeAssignment = false
        every {
            mockSettings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707)
        } returns false
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(any(), any(), any(), any(), any(), any())
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_source".toToken<PRODUCT>()),
            postSlottingCandidateSetIdByProductToken = mapOf(),
        )
        every {
            mockSettings.getAndRecordAssignment(any<RetailerSessionData>(), PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
        } answers {
            recordedPrioritizeAssignment = true
            false
        }

        recommender.produces(makeUpdateContext(), buyModeTreatment = BuyModePdpTreatment.Ineligible)

        assertThat(recordedPrioritizeAssignment).isTrue()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `produces serves legacy grid with ineligible or missing treatment`(missingTreatment: Boolean) {
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(any(), any(), any(), any(), any(), any())
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_source".toToken<PRODUCT>()),
            postSlottingCandidateSetIdByProductToken = mapOf(),
        )

        val result = (
            recommender.produces(
                makeUpdateContext(hasRetailerSession = false),
                buyModeTreatment = if (missingTreatment) null else BuyModePdpTreatment.Ineligible,
            ) as ProductPageMiniShopMoreFromBrandSduiData?
            )!!

        assertThat(result.buyModeTreatment).isEqualTo(BuyModePdpTreatment.Ineligible)
        assertThat(result.recoveryKeys.single().token).isEqualTo("p_source".toToken<PRODUCT>())
    }

    @Test
    fun `finalAdjustment keeps the product candidate ids of surviving recovery keys`() {
        val gridProducts = List(5) { ProductForEnrichment(token = "p_$it".toToken(), impressionId = "candidate_$it") }
        val gridData = moreFromBrandData(gridProducts)
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(MiniShopSlot.GRID to gridProducts.map { it.token }),
            hasGrid = true,
            showBrandHeader = true,
        )

        val result = recommender.finalAdjustment(
            context = makeContext(maxResultsForGrid = 10),
            ownData = gridData,
            allRecommenderData = listOf(gridData),
        )

        assertThat(result!!.recoveryKeys).containsExactlyElementsOf(gridProducts)
    }

    @Test
    fun `produces tags search products with the more-from-brand candidate set`() {
        every { mockSettings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns true
        every {
            mockSettings.getAndRecordAssignment(any<RetailerSessionData>(), PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
        } returns false
        val searchProducts = List(3) { ProductForEnrichment(token = "p_$it".toToken(), impressionId = "candidate_$it") }
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = any(),
                brandToken = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                surface = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "request_id",
            rpcProducts = searchProducts.map { it.toProto() },
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        val context = makeUpdateContext()
        every { context.brand } returns LayoutBrand(token = brandToken.id)
        every { context.retailerTokenOptional } returns retailerToken

        val result = recommender.produces(context, buyModeTreatment = BuyModePdpTreatment.Ineligible) as ProductPageMiniShopMoreFromBrandSduiData

        assertThat(result.recoveryKeys).isEqualTo(
            searchProducts.map { it.copy(postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID) },
        )
    }

    @Test
    fun `produces tags only frequently-bought-together products with their candidate set on the legacy path`() {
        every { mockSettings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns false
        every {
            mockSettings.getAndRecordAssignment(any<RetailerSessionData>(), PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
        } returns false
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(any(), any(), any(), any(), any(), any())
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_fbt".toToken(), "p_co_purchase".toToken()),
            postSlottingCandidateSetIdByProductToken = mapOf("p_fbt" to POST_SLOTTING_CANDIDATE_SET_ID),
        )
        every { impressionsRecorder.generateImpressionId() } returnsMany listOf("candidate_fbt", "candidate_co_purchase")
        val context = makeUpdateContext()

        val result = recommender.produces(context, buyModeTreatment = BuyModePdpTreatment.Ineligible) as ProductPageMiniShopMoreFromBrandSduiData

        assertThat(result.recoveryKeys.map { it.impressionId to it.postSlottingCandidateSetId }).containsExactly(
            "candidate_fbt" to POST_SLOTTING_CANDIDATE_SET_ID,
            "candidate_co_purchase" to null,
        )
    }

    @ParameterizedTest
    @EnumSource(MiniShopExposureCase::class)
    fun `produces expands candidate pool only for Buy Mode treatment with known journey`(case: MiniShopExposureCase) {
        every { mockSettings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns false
        every {
            mockSettings.getAndRecordAssignment(any<RetailerSessionData>(), PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
        } returns false
        val expandCandidatePoolArgs = mutableListOf<Boolean>()
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(any(), any(), any(), any(), any(), any())
        } answers {
            expandCandidatePoolArgs.add(arg(5))
            MoreFromBrandRecommendations(
                productTokens = listOf("p_source".toToken<PRODUCT>()),
                postSlottingCandidateSetIdByProductToken = mapOf(),
            )
        }

        recommender.produces(
            makeUpdateContext(),
            buyModeTreatment = case.treatment,
        )

        assertThat(expandCandidatePoolArgs).containsExactly(case == MiniShopExposureCase.KNOWN)
    }

    @Test
    fun `convert emits legacy evaluate tiles without brand info when the evaluate experiment is off`() {
        val grid = convertedGrid()

        assertThat(grid.tiles.map { it.productTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(tileProducts.map { it.token }.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
            assertThat(tile.productTile!!.brandInfo).isNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    fun `convert emits renderable tiles without brand info when the evaluate experiment is on`() {
        enableRenderableTiles()

        val grid = convertedGrid()

        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(tileProducts.map { it.token }.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
    }

    /**
     * A renderable tile derives its media section from the tile data the factory adapts, so the carousel has to
     * be on the lean tile before the tile is built. Writing it onto the finished tile instead left renderable
     * tiles rendering a single image.
     * [com.faire.layout.product_tiles.presentation.sections.MediaSectionMapperTest] covers the mapping itself.
     */
    @Test
    fun `convert carousels every image of a renderable tile when the carousel experiment is on`() {
        every {
            mockSettings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602)
        } returns true
        enableRenderableTiles()

        convertedGrid(batch = tileBatch(imagesPerTile = 2))

        assertThat(adaptedProductTiles).hasSize(tileProducts.size)
        assertThat(adaptedProductTiles).allSatisfy { productTile ->
            assertThat(productTile.images).hasSize(2)
            val carousel = productTile.imageCarouselConfig!!
            assertThat(carousel.mobileAndAbove!!.enabled).isTrue()
            assertThat(carousel.mobileAndAbove!!.loop).isTrue()
            assertThat(carousel.mobileAndAbove!!.dots).isTrue()
            assertThat(carousel.desktopAndAbove!!.enabled).isFalse()
        }
        assertThat(adaptedProductTiles.map { it.imageCarouselConfig?.mobileAndAbove?.showHint })
            .containsExactly(true, false, false)
    }

    @Test
    fun `convert leaves renderable tiles without a carousel when the carousel experiment is off`() {
        enableRenderableTiles()

        convertedGrid(batch = tileBatch(imagesPerTile = 2))

        assertThat(adaptedProductTiles).hasSize(tileProducts.size)
        assertThat(adaptedProductTiles).allSatisfy { productTile ->
            assertThat(productTile.imageCarouselConfig).isNull()
        }
    }

    /** Both buckets are assigned on the first tile that could show a carousel, so the experiment can be read out. */
    @Test
    fun `convert assigns the carousel experiment on the first multi-image renderable tile`() {
        enableRenderableTiles()

        val grid = convertedGrid(batch = tileBatch(imagesPerTile = 2))

        assertThat(grid.tiles.map { it.assignsCarouselExperimentOnView() }).containsExactly(true, false, false)
    }

    @Test
    fun `convert leaves the carousel experiment unassigned when no tile has more than one image`() {
        enableRenderableTiles()

        val grid = convertedGrid(batch = tileBatch(imagesPerTile = 1))

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.assignsCarouselExperimentOnView()).isFalse()
        }
    }

    @Test
    fun `convert carousels legacy tiles when the carousel experiment is on`() {
        every {
            mockSettings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602)
        } returns true

        val grid = convertedGrid(batch = tileBatch(imagesPerTile = 2))

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.product!!.imageCarousel!!.mobileAndAbove!!.enabled).isTrue()
        }
        assertThat(grid.tiles.map { it.assignsCarouselExperimentOnView() }).containsExactly(true, false, false)
    }

    /**
     * The PDP-redesign xLarge bump lives on `GridComponent.columnLayout`, so it is applied per-recommender rather
     * than by [ProductPageLayoutCompiler]'s component-level adjustments. It must survive the tile-shape swap.
     */
    @Test
    fun `convert keeps the PDP redesign xLarge column bump when the evaluate experiment is on`() {
        every { mockSettings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns true
        enableRenderableTiles()

        val grid = convertedGrid()

        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove).isEqualTo(PDP_XLARGE_GRID_COLUMNS)
    }

    @Test
    fun `convert keeps the legacy LayoutElement path legacy when the evaluate experiment is on`() {
        enableRenderableTiles()

        val component = recommender.convert(
            context = convertContext().setConvertToLegacyLayoutElementComponents(true),
            data = moreFromBrandData(tileProducts),
            batch = tileBatch(),
        ).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.LARGE_PRODUCT_GRID)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(tileProducts.map { it.token }.map { it.id })
        assertThat(component.gridComponent).isNull()
    }

    private fun convertedGrid(batch: TileBatch = tileBatch()): GridComponent = recommender.convert(
        context = convertContext(),
        data = moreFromBrandData(tileProducts),
        batch = batch,
    ).single().gridComponent!!

    private fun convertContext(): UnimplementedLayoutCompilerContext {
        // `retailerToken` resolves to LayoutCompilerContext's throwing lazy inside the object body.
        val contextRetailerToken = retailerToken
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = FakeRetailerSessionData(contextRetailerToken)
            override val retailerTokenOptional: Token<RETAILER> = contextRetailerToken
        }
        context.setRequest(ProductPageLayoutRequest(isSDUI = true))
        context.setIdentifier("p_source")
        context.setRequestId("req-convert")
        context.setPlatform(LayoutElement.Platform.WEB)
        context.setDisplayPage(LayoutElement.DisplayPage.PRODUCT_PAGE)
        return context
    }

    private fun tileBatch(imagesPerTile: Int = 0): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(tileProducts) } returns tileProducts.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = product.token.id, brandToken = brandToken.id),
                    images = List(imagesPerTile) {
                        ProductTileData.Image(url = "https://faire.com/${product.token}-$it.png")
                    },
                ),
                brand = LeanProductTile.Brand(token = brandToken.id, name = "Test Brand"),
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun enableRenderableTiles() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(capture(adaptedProductTiles), any()) } answers {
            val productTile = firstArg<ProductTileData>()
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = productTile.product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(brandToken = brandToken.id),
            )
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns adaptor
    }

    private fun Tile.assignsCarouselExperimentOnView(): Boolean =
        onView.any { it.assignSetting?.settingName == MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name }

    private fun makeContext(
        maxResultsForGrid: Int? = null,
        hasRetailerSession: Boolean = false,
    ): LayoutCompilerContext = mockk {
        every { request } returns ProductPageLayoutRequest(maxResultsForGrid = maxResultsForGrid)
        every { sessionData } returns if (hasRetailerSession) {
            mockk<SessionData>(relaxed = true) {
                every { retailerToken } returns "r_123".toToken()
            }
        } else {
            mockk<SessionData>(relaxed = true) {
                every { retailerToken } returns null
            }
        }
        every { requestInformation } returns mockk {
            every { isIosApp } returns false
            every { isAndroidApp } returns false
        }
        every { getEffectiveRecoveryKeys(any<RecommenderDataWithProductTiles>()) } answers {
            firstArg<RecommenderDataWithProductTiles>().recoveryKeys
        }
    }

    private fun makeUpdateContext(hasRetailerSession: Boolean = true): LayoutCompilerContext = mockk(relaxed = true) {
        every { layoutCompiler } returns null
        every { sessionData } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns if (hasRetailerSession) "r_123".toToken() else null
        }
        every { request } returns ProductPageLayoutRequest(isSDUI = true)
        every { identifier } returns "p_source"
        every { brand } returns null
        every { requestInformation.platformId } returns "web"
    }

    private fun products(count: Int, prefix: String = "p"): List<ProductForEnrichment> =
        List(count) { ProductForEnrichment(token = "${prefix}_$it".toToken()) }

    private fun moreFromBrandData(
        products: List<ProductForEnrichment>,
        showVerticalImagery: Boolean? = null,
        buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): ProductPageMiniShopMoreFromBrandSduiData = ProductPageMiniShopMoreFromBrandSduiData(
        buyModeTreatment = buyModeTreatment,
        recommenderClassName = recommender.getRecommenderClassName(),
        recoveryKeys = products,
        platformId = "web",
        showVerticalImagery = showVerticalImagery,
    )
}
