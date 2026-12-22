package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.components.FaireSourceMiniShopCarouselHeader
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutElement.DisplayPage.BRAND_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LayoutElement.Type.VERTICALLY_EXPANDABLE_PRODUCT_GRID
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection.ProductTileTag
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class BrandPageFaireSourceMiniShopProductGridSduiRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val faireSourceProductsService = mockk<FaireSourceProductsService>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val faireSourceMiniShopComponentProvider = mockk<FaireSourceMiniShopComponentProvider>()
    private val settings = mockk<Settings>()
    private val carouselBuilderSettings = mockk<Settings>(relaxed = true)
    private val carouselBuilderRetailerSession = mockk<RetailerSessionData>(relaxed = true)
    private val carouselBuilderSessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns carouselBuilderRetailerSession
    }

    init {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns 1
        every {
            carouselBuilderSettings.get(carouselBuilderRetailerSession, SDUI_SLATE_CAROUSEL_261006)
        } returns false
    }

    private val tileResolver = testRecommenderProductTileResolver(
        requestInformationProvider = actionScopedRequestInformation,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationResolver = sduiNavigationLinkResolver,
    )
    private val recommender = buildRecommender(isSDUITextSiblingDualWriteEnabled = false)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val products = productTokens.map { ProductForEnrichment(token = it) }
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
            .isEqualTo(BrandPageFaireSourceMiniShopProductGridSduiRecommender.MAXIMUM_RECOMMENDATION_TILES)
    }

    @Test
    fun `update returns null when the retailer token is missing`() {
        // The strict service mock has no stub, so reaching it would throw before this assertion.
        assertThat(recommender.resolveUpdatedData(compilerContext(retailerToken = null))).isNull()
    }

    @Test
    fun `update returns null when the brand and retailer are not FBF-eligible`() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = any(),
                retailerToken = retailerToken,
            )
        } returns false

        // The strict service mock has no stub, so reaching it would throw before this assertion.
        assertThat(recommender.resolveUpdatedData(compilerContext())).isNull()
    }

    @Test
    fun `update returns null when the service returns no products`() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), retailerToken)
        } returns true
        every {
            faireSourceProductsService.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = any(),
                productToken = null,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
            )
        } returns listOf()

        assertThat(recommender.resolveUpdatedData(compilerContext())).isNull()
    }

    @Test
    fun `update returns updated data populated from the shared service`() {
        stubEligibleRankedProducts()

        val data = recommender.resolveUpdatedData(compilerContext())!!
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        assertThat(recommender.convert(compilerContext(), updatedData(), TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a web grid with clip truncation, an xLarge column, and logging`() {
        stubUrlFactory()

        val component = recommender.convert(compilerContext(), updatedData(), batchReturning()).single()

        val grid = component.gridComponent!!
        assertThat(grid.tiles).hasSize(productTokens.size)
        // No title for this surface.
        assertThat(grid.gridTitle).isNull()
        // Web preset (request information not in scope -> not an app): clip truncation with an added
        // xLarge column, matching the legacy converter's web branch.
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove).isEqualTo(6)
        assertThat(grid.truncationBehaviour?.clip?.maxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.clip?.maxRows).isEqualTo(4)
        assertThat(component.loggingData?.componentName).isEqualTo("unknown_brand_page_faire_source_product_grid")
        // Container spacing parity with the legacy finalizeSDUIComponent.
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveBottomSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
        assertThat(grid.tiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }
    }

    @Test
    fun `convert wraps recovered tiles in an expandable grid with mobile logging on app`() {
        asMobileApp()
        stubUrlFactory()

        val component = recommender.convert(compilerContext(), updatedData(), batchReturning()).single()

        val grid = component.gridComponent!!
        assertThat(grid.tiles).hasSize(productTokens.size)
        assertThat(grid.gridTitle).isNull()
        // App preset: expandable grid (no clip, no xLarge column) matching the legacy converter's app branch.
        assertThat(grid.truncationBehaviour?.expand?.collapsedMaxRows).isEqualTo(4)
        assertThat(grid.responsiveTruncationBehaviour?.tabletAndAbove?.expand?.collapsedMaxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.expand?.collapsedMaxRows).isEqualTo(4)
        assertThat(grid.truncationBehaviour?.clip).isNull()
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.tabletAndAbove).isEqualTo(4)
        assertThat(grid.columnLayout?.fixed?.responsiveNumColumns?.xLargeAndAbove).isNull()
        assertThat(component.loggingData?.componentName).isEqualTo("mobile_brand_page_faire_source_product_grid")
        // Container spacing parity with the legacy finalizeSDUIComponent.
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveBottomSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
        assertThat(grid.tiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }
    }

    @Test
    @Requirement("BPIS-5")
    fun `convert emits a single-row carousel without a header when the feed compiler has no brand data`() {
        stubUrlFactory()

        val component = recommender.convert(feedCompilerContext(), updatedData(), batchReturning()).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.gridComponent).isNull()
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.tiles).allSatisfy {
            assertThat(it.renderableProductTile).isNull()
        }
        assertCarouselHasNoMiniShopHeader(component)
    }

    @Test
    @Requirement("BPIS-5")
    fun `convert puts the mini shop header on the feed carousel on web`() {
        stubUrlFactory()
        val header = stubMiniShopHeader()

        val component = recommender.convert(
            feedCompilerContextWithBrand(Platform.WEB),
            updatedData(),
            batchReturning(),
        ).single { it.carouselComponent != null }

        with(component.carouselComponent!!) {
            assertThat(title!!.text).isEqualTo(header.title.text)
            assertThat(ctaButton).isEqualTo(header.ctaButton)
        }
        with(component.carouselComponent!!.subTitle!!) {
            assertThat(text).isEqualTo(header.subTitle.text)
            assertThat(suffixCTA).isEqualTo(header.subTitle.suffixCTA)
            assertThat(suffixCTAOnClick).isEqualTo(header.subTitle.suffixCTAOnClick)
        }
        assertThat(component.carouselComponent!!.subTitleElement).isNull()
        assertThat(component.onView).containsAll(header.onView)
    }

    @Test
    fun `convert keeps the mini shop subtitle CTA on the SDUIText sibling when dual-write is enabled`() {
        stubUrlFactory()
        val header = stubMiniShopHeader()

        val component = buildRecommender(isSDUITextSiblingDualWriteEnabled = true).convert(
            feedCompilerContextWithBrand(Platform.WEB),
            updatedData(),
            batchReturning(),
        ).single { it.carouselComponent != null }

        val segments = component.carouselComponent!!.subTitleElement!!.slateTextSegments
        assertThat(segments.map { it.content })
            .containsExactly(header.subTitle.text, "\n${header.subTitle.suffixCTA}")
        assertThat(segments.last().textOnClick).isEqualTo(header.subTitle.suffixCTAOnClick)
    }

    @Test
    fun `convert renders the mini shop header as a Slate header when the Slate carousel experiment is on`() {
        stubUrlFactory()
        val header = stubMiniShopHeader()
        every {
            carouselBuilderSettings.get(carouselBuilderRetailerSession, SDUI_SLATE_CAROUSEL_261006)
        } returns true

        val component = recommender.convert(
            feedCompilerContextWithBrand(Platform.WEB),
            updatedData(),
            batchReturning(),
        ).single { it.carouselComponent != null }

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(header.title.text)
            assertThat(header_!!.description).isEqualTo(header.subTitle.text)
            assertThat(title).isNull()
            assertThat(subTitle).isNull()
        }
        assertThat(component.onView).containsAll(header.onView)
    }

    @Test
    fun `convert leaves the mini shop header off the feed carousel below the min product limit`() {
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns productTokens.size + 1
        stubUrlFactory()

        val component = recommender.convert(
            feedCompilerContextWithBrand(Platform.WEB),
            updatedData(),
            batchReturning(),
        ).single { it.carouselComponent != null }

        assertCarouselHasNoMiniShopHeader(component)
    }

    @Test
    @Requirement("BPIS-5")
    fun `convert puts the mini shop header on the app feed carousel with an arrow CTA and a shop-all tile`() {
        asMobileApp()
        stubUrlFactory()
        val header = stubMiniShopHeader(isMobileApp = true)

        val component = recommender.convert(
            feedCompilerContextWithBrand(Platform.APP),
            updatedData(),
            batchReturning(),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(title!!.text).isEqualTo(header.title.text)
            assertThat(ctaButton).isEqualTo(header.ctaButton)
            assertThat(subTitle!!.suffixCTA).isEqualTo(header.subTitle.suffixCTA)
            assertThat(subTitle!!.suffixCTAOnClick).isEqualTo(header.subTitle.suffixCTAOnClick)
            assertThat(tiles).hasSize(productTokens.size)
            assertThat(tiles.mapNotNull { it.buttonTile }).isEmpty()
        }
        assertThat(component.onView).containsAll(header.onView)
    }

    @Test
    fun `convert emits renderable tiles keeping the Faire Source tag in the web grid under the evaluate experiment`() {
        enableRenderableTiles()
        stubUrlFactory()

        val grid = recommender.convert(
            compilerContext(),
            updatedData(),
            batchReturning(enrichedTiles(tags = listOf(faireSourceTagData))),
        ).single().gridComponent!!

        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile!!.tags!!.tags).containsExactly(faireSourceTag)
        }
    }

    @Test
    fun `convert emits renderable tiles in the app expandable grid under the evaluate experiment`() {
        asMobileApp()
        enableRenderableTiles()
        stubUrlFactory()

        val grid = recommender.convert(compilerContext(), updatedData(), batchReturning()).single().gridComponent!!

        assertThat(grid.truncationBehaviour?.expand?.collapsedMaxRows).isEqualTo(4)
        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert emits renderable tiles in the feed carousel under the evaluate experiment`() {
        enableRenderableTiles()
        stubUrlFactory()

        val component = recommender.convert(feedCompilerContext(), updatedData(), batchReturning())
            .single { it.carouselComponent != null }

        val carousel = component.carouselComponent!!
        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert keeps legacy tiles on the feed carousel when the evaluate experiment is off for this retailer`() {
        enableRenderableTiles()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
        stubUrlFactory()

        val component = recommender.convert(feedCompilerContext(), updatedData(), batchReturning())
            .single { it.carouselComponent != null }

        assertThat(component.carouselComponent!!.tiles).allSatisfy {
            assertThat(it.renderableProductTile).isNull()
        }
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val batch = batchReturning(enrichedTiles().entries.reversed().associate { it.key to it.value })

        val grid: GridComponent = recommender.convert(compilerContext(), updatedData(), batch).single().gridComponent!!

        val renderedTokens = grid.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")
        val batch = batchReturning(enrichedTiles(brand = brand))
        val data = updatedData()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(VERTICALLY_EXPANDABLE_PRODUCT_GRID)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(BRAND_PAGE)
        assertThat(layoutElement.mainText).isNull()
        assertThat(layoutElement.onClickEventName).isEqualTo("unknown_brand_page_faire_source_mini_shop_product_grid")
        assertThat(layoutElement.recommenderClassName)
            .isEqualTo("BrandPageFaireSourceMiniShopProductGridSduiRecommender")
        assertThat(layoutElement.loggingData?.requestId).isEqualTo(REQUEST_ID)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips retrieval when the Faire Source slot is not on the feed page`() {
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true) {
            every { getPageTemplate(any()) } returns mockk {
                every { orderedRecommenderClassNames(any()) } returns
                    listOf("BrandPageFaireSourceMiniShopProductGridSduiRecommender")
            }
        }
        val context = compilerContext().setLayoutCompiler(feedCompiler).setPageNumber(1).setPageSize(60)
        val gate = feedGate(catalogTotal = 5_000L)
        stubEligibleRankedProducts()

        assertThat(recommender.produces(context, gate)).isNull()
    }

    private fun stubEligibleRankedProducts() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = any(),
                retailerToken = retailerToken,
            )
        } returns true
        every {
            faireSourceProductsService.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = any(),
                productToken = null,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
            )
        } returns productTokens.map { ProductForEnrichment(token = it) }.map { it.toProto() }
    }

    private fun compilerContext(retailerToken: Token<RETAILER>? = this.retailerToken): UnimplementedLayoutCompilerContext {
        val session = retailerSession()
        val contextRetailerToken = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
            override val retailer: LayoutRetailer? = null
        }.apply {
            setDisplayPage(BRAND_PAGE)
            setIdentifier(brandToken.id)
            setRequestId(REQUEST_ID)
        }
    }

    private fun feedCompilerContext(platform: Platform = Platform.WEB): LayoutCompilerContext {
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true) {
            every { renderFaireSourceAsInlineCarousel } returns true
        }
        return compilerContext()
            .setLayoutCompiler(feedCompiler)
            .setPlatform(platform)
    }

    private fun buildRecommender(
        isSDUITextSiblingDualWriteEnabled: Boolean,
    ): BrandPageFaireSourceMiniShopProductGridSduiRecommender = BrandPageFaireSourceMiniShopProductGridSduiRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
        faireSourceProductsService = faireSourceProductsService,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = tileResolver,
            requestInformationProvider = actionScopedRequestInformation,
        ),
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = tileResolver,
            settings = carouselBuilderSettings,
            sessionDataProvider = carouselBuilderSessionDataProvider,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isSDUITextSiblingDualWriteEnabled),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        faireSourceMiniShopComponentProvider = faireSourceMiniShopComponentProvider,
        settings = settings,
    )

    private fun feedCompilerContextWithBrand(platform: Platform = Platform.WEB): LayoutCompilerContext =
        feedCompilerContext(platform).setLayoutBrand(LayoutBrand(token = brandToken.id, name = BRAND_NAME))

    private fun updatedData(): BrandPageFaireSourceMiniShopProductGridUpdatedData = BrandPageFaireSourceMiniShopProductGridUpdatedData(
        recommenderClassName = "BrandPageFaireSourceMiniShopProductGridSduiRecommender",
        recoveryKeys = products,
    )

    private fun assertCarouselHasNoMiniShopHeader(component: Component) {
        with(component.carouselComponent!!) {
            assertThat(title).isNull()
            assertThat(subTitle).isNull()
            assertThat(ctaButton).isNull()
        }
        assertThat(component.onView).isEmpty()
    }

    private fun enrichedTiles(
        brand: LeanProductTile.Brand? = null,
        tags: List<ProductTileData.Tag> = listOf(),
    ): Map<ProductForEnrichment, EnrichedProductTile> = products.associateWith { rpc ->
        EnrichedProductTile(
            productTile = ProductTileData(
                product = ProductTileData.Product(token = rpc.token.id),
                tags = tags,
            ),
            brand = brand,
            quickAddProductTile = null,
        )
    }

    private fun batchReturning(
        tilesByProduct: Map<ProductForEnrichment, EnrichedProductTile> = enrichedTiles(),
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns tilesByProduct
        return batch
    }

    private fun asMobileApp() {
        every { actionScopedRequestInformation.getIfInScope() } returns
            mockk<RequestInformation>(relaxed = true) {
                every { isMobileApp } returns true
                every { platformId } returns "mobile"
            }
    }

    private fun stubMiniShopHeader(isMobileApp: Boolean = false): FaireSourceMiniShopCarouselHeader {
        val header = FaireSourceMiniShopCarouselHeader(
            title = TextElement(text = CAROUSEL_HEADER_TITLE),
            subTitle = TextElement(
                text = CAROUSEL_HEADER_SUBTITLE,
                suffixCTA = CAROUSEL_HEADER_SUBTITLE_CTA,
                suffixCTAOnClick = listOf(Action(logEvent = LoggingAction(eventName = CAROUSEL_HEADER_SUBTITLE_CTA_EVENT_NAME))),
            ),
            ctaButton = ButtonElement(
                text = CAROUSEL_HEADER_CTA_BUTTON_TEXT,
                onClick = listOf(Action(navigate = NavigateAction(link = CAROUSEL_HEADER_SHOP_URL))),
            ),
            shopAllLabel = CAROUSEL_HEADER_CTA_BUTTON_TEXT,
            onView = listOf(Action(logEvent = LoggingAction(eventName = CAROUSEL_HEADER_VIEW_EVENT_NAME))),
        )
        every {
            faireSourceMiniShopComponentProvider.getCarouselHeader(
                brandToken = brandToken,
                brandName = BRAND_NAME,
                requestId = REQUEST_ID,
                source = FaireSourceMiniShopSource.BRAND_PAGE,
                isMobileApp = isMobileApp,
            )
        } returns header
        return header
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun enableRenderableTiles() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(any(), any()) } answers {
            val productTile = firstArg<ProductTileData>()
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = productTile.product?.token),
                tags = RenderableProductTileTagsSection(tags = productTile.toLeanProductTile().tags),
            )
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns adaptor
    }
}

private const val REQUEST_ID = "test-request"
private const val BRAND_NAME = "Acme"
private const val CAROUSEL_HEADER_TITLE = "Bundle with Acme and share the minimum"
private const val CAROUSEL_HEADER_SUBTITLE = "Order together with one minimum."
private const val CAROUSEL_HEADER_SUBTITLE_CTA = "How it works"
private const val CAROUSEL_HEADER_CTA_BUTTON_TEXT = "Shop all Faire Source"
private const val CAROUSEL_HEADER_SHOP_URL = "https://www.faire.com/source"
private const val CAROUSEL_HEADER_VIEW_EVENT_NAME = "brand_page-faire_source_header-view"
private const val CAROUSEL_HEADER_SUBTITLE_CTA_EVENT_NAME = "brand_page-faire_source_how_it_works-click"
