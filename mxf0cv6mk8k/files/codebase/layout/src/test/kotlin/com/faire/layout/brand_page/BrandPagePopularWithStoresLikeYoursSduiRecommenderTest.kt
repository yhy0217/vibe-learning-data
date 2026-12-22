package com.faire.layout.brand_page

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
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.recommendations.sdui.PslyCarouselBuilder
import com.faire.layout.recommendations.sdui.PslySeeMoreCtaBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.BRAND_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.BRAND_PAGE_POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SEE_MORE_LINK = "/see-more?seeMoreType=6"
private const val SHOP_ALL = "Shop all"
private const val APP_SEE_MORE_LINK = "https://www.faire.com/see-more?seeMoreType=6&title=app"
private const val CAROUSEL_TITLE = "Popular with stores like yours"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPagePopularWithStoresLikeYoursSduiRecommenderTest {
    private val popularWithStoreLikeYourRecommendationService = mockk<PopularWithStoreLikeYourRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val seeMoreCtaBuilder = mockk<PslySeeMoreCtaBuilder>()
    private val requestInformation = mockk<RequestInformation>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val capturedAdaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private var renderableGateReads = 0

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.isWebMobile } returns false
        every { seeMoreCtaBuilder.build(title = CAROUSEL_TITLE, isMobileApp = false) } returns seeMoreCta(SEE_MORE_LINK)
        every { seeMoreCtaBuilder.build(title = CAROUSEL_TITLE, isMobileApp = true) } returns seeMoreCta(APP_SEE_MORE_LINK)
        every { seeMoreCtaBuilder.buildButton(seeMoreCta(SEE_MORE_LINK), false) } returns
            ctaButton(SEE_MORE_LINK, SHOP_ALL)
        every { seeMoreCtaBuilder.buildButton(seeMoreCta(SEE_MORE_LINK), true) } returns
            ctaButton(SEE_MORE_LINK, "")
        every { seeMoreCtaBuilder.buildButton(seeMoreCta(APP_SEE_MORE_LINK), true) } returns
            ctaButton(APP_SEE_MORE_LINK, "")
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } answers {
            renderableGateReads++
            resolvedAdaptor
        }
        every { renderableTileAdaptor.adapt(any(), capture(capturedAdaptorContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(
                    brandToken = secondArg<RenderableProductTileAdaptorContext>().brand?.token,
                ),
            )
        }
    }

    private val recommender = BrandPagePopularWithStoresLikeYoursSduiRecommender(
        popularWithStoreLikeYourRecommendationService = popularWithStoreLikeYourRecommendationService,
        pslyCarouselBuilder = PslyCarouselBuilder(
            productCarouselBuilder = testRecommenderProductCarouselBuilder(
                tileResolver = testRecommenderProductTileResolver(
                    requestInformationProvider = requestInformationProvider,
                    urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                    navigationResolver = sduiNavigationLinkResolver,
                ),
            ),
            genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
            renderableTileAdaptorResolver = renderableTileAdaptorResolver,
            seeMoreCtaBuilder = seeMoreCtaBuilder,
        ),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

    @Test
    fun `update returns null when session data is not retailer session`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null

        assertThat(recommender.resolveUpdatedData(compilerContext(session = session))).isNull()
    }

    @Test
    fun `update returns null when service returns no carousel`() {
        val context = compilerContext(session = retailerSession())
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = null,
                displayPage = any(),
            )
        } returns null

        assertThat(recommender.resolveUpdatedData(context)).isNull()
    }

    @Test
    fun `update returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        val carousel = PopularWithStoreLikeYourRecommendationService.Carousel(
            mainText = "Popular with stores like yours",
            onClickEventName = "brand_page_popular_with_stores_like_yours_gst",
            productTokens = productTokens,
            settingToAssignOnClientView = "test_setting",
            hiddenForExperiment = false,
            showSeeMoreCta = true,
            isPredictedGnn = false,
        )
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = null,
                displayPage = any(),
            )
        } returns carousel

        val data = recommender.resolveUpdatedData(context)!!

        assertThat(data.mainText).isEqualTo("Popular with stores like yours")
        assertThat(data.onClickEventName).isEqualTo("brand_page_popular_with_stores_like_yours_gst")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
        assertThat(data.settingToAssignOnClientView).isEqualTo("test_setting")
        assertThat(data.showSeeMoreCta).isTrue()
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = carouselData(productTokens.map { ProductForEnrichment(token = it) })

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the supplied title and logging`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Popular with stores like yours")
        assertThat(component.loggingData?.componentName).isEqualTo("brand_page_popular_with_stores_like_yours_gst")
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        // Parity with the legacy brand-page carousel control: primary navigation control and XXL
        // horizontal spacing must be present (regression-guard for the RecommenderProductCarouselBuilder defaults).
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.backgroundColor).isNotEqualTo(ColorTokenKey.CORE_BACKGROUND_SECONDARY)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val products = products()
        val tilesByProduct = enrichedTiles(products, brand = null)
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        // Return the recovered tiles in reversed iteration order to prove the recommender re-orders
        // by recovery key rather than relying on the map's iteration order.
        every { batch.recoverProductTiles(products) } returns
            tilesByProduct.entries.reversed().associate { it.key to it.value }

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batch,
        ).single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert attaches an assign-setting action on view for the settings to assign`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products, settingToAssignOnClientView = "test_setting"),
            batchRecovering(products),
        ).single()

        assertThat(component.onView)
            .containsExactly(Action(assignSetting = AssignSettingAction(settingName = "test_setting")))
    }

    @Test
    fun `update marks the data as a no-op placeholder when the service returns a placeholder carousel`() {
        val context = compilerContext(session = retailerSession())
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = null,
                displayPage = any(),
            )
        } returns PopularWithStoreLikeYourRecommendationService.Carousel(
            mainText = "Popular with stores like yours",
            onClickEventName = "brand_page_popular_with_stores_like_yours_assignment",
            productTokens = listOf(),
            settingToAssignOnClientView = "test_setting",
            hiddenForExperiment = true,
            showSeeMoreCta = false,
            isPredictedGnn = false,
        )

        val data = recommender.resolveUpdatedData(context)!!

        assertThat(data.type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
        assertThat(data.recoveryKeys).isEmpty()
    }

    @Test
    fun `convert emits an invisible spacer carrying the assign-setting action for a placeholder`() {
        val data = carouselData(listOf(), settingToAssignOnClientView = "test_setting")
            .copy(hiddenForExperiment = true)

        val component = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)
            .single()

        assertThat(component.spacerComponent)
            .isEqualTo(SDUISpacerComponentFactory.buildSpacer(SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing))
        assertThat(component.carouselComponent).isNull()
        assertThat(component.loggingData!!.componentName).isEqualTo(data.onClickEventName)
        assertThat(component.onView)
            .containsExactly(Action(assignSetting = AssignSettingAction(settingName = "test_setting")))
    }

    @Test
    fun `convert emits a no-op layout element carrying the setting on the legacy endpoint for a placeholder`() {
        val data = carouselData(listOf(), settingToAssignOnClientView = "test_setting")
            .copy(hiddenForExperiment = true)
        val context = compilerContext(session = retailerSession()).setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.layoutElement!!.type).isEqualTo(NO_OP_LAYOUT_ELEMENT)
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView)
            .containsExactly("test_setting")
    }

    @Test
    fun `convert keeps legacy tiles carrying per-tile brand info when the renderable gate is off`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile!!.brand!!.token).isEqualTo(brand.token)
        }
    }

    @Test
    fun `convert emits renderable tiles carrying per-tile brand info when the renderable gate is on`() {
        enableRenderableTile()
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken).isEqualTo(brand.token)
        }
    }

    @Test
    fun `convert keeps the cross-brand discovery variant when the renderable gate is on`() {
        enableRenderableTile()
        stubUrlFactory()
        val products = products()

        recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products, brand = brand),
        )

        assertThat(capturedAdaptorContexts).hasSize(productTokens.size)
        assertThat(capturedAdaptorContexts).allSatisfy { adaptorContext ->
            assertThat(adaptorContext.variant).isEqualTo(DISCOVERY_TILE)
        }
    }

    @Test
    fun `convert keeps the carousel chrome when the renderable gate is on`() {
        stubUrlFactory()
        val products = products()
        val legacyComponent = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        enableRenderableTile()
        val renderableComponent = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(renderableComponent.carouselComponent!!.title).isEqualTo(legacyComponent.carouselComponent!!.title)
        assertThat(renderableComponent.carouselComponent!!.style).isEqualTo(legacyComponent.carouselComponent!!.style)
        assertThat(renderableComponent.style).isEqualTo(legacyComponent.style)
        assertThat(renderableComponent.loggingData).isEqualTo(legacyComponent.loggingData)
    }

    @Test
    fun `convert stays on the legacy LayoutElement path without reading the renderable gate`() {
        enableRenderableTile()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.layoutElement!!.layoutElementData.map { it.leanProductWithBrandTile!!.brand })
            .containsOnly(brand)
        assertThat(renderableGateReads).isEqualTo(0)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(BRAND_PAGE)
        assertThat(layoutElement.mainText).isEqualTo("Popular with stores like yours")
        assertThat(layoutElement.onClickEventName).isEqualTo("brand_page_popular_with_stores_like_yours_gst")
        assertThat(layoutElement.recommenderClassName)
            .isEqualTo("BrandPagePopularWithStoresLikeYoursSduiRecommender")
        assertThat(layoutElement.loggingData?.componentContainerDefinition)
            .isEqualTo(
                ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = BRAND_PAGE_POPULAR_WITH_STORES_LIKE_YOURS,
                        productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            )
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    fun `convert adds the shop all button to the carousel when the carousel allows it`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products).copy(showSeeMoreCta = true),
            batchRecovering(products, brand = brand),
        ).single()

        with(component.carouselComponent!!.ctaButton!!) {
            assertThat(text).isEqualTo(SHOP_ALL)
            assertThat(onClick.single().navigate!!.link).isEqualTo(SEE_MORE_LINK)
        }
    }

    @Test
    fun `convert builds the shop all button for the mobile app on the app platform`() {
        every { requestInformation.isMobileApp } returns true
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()).setPlatform(LayoutElement.Platform.APP),
            carouselData(products).copy(showSeeMoreCta = true),
            batchRecovering(products, brand = brand),
        ).single()

        with(component.carouselComponent!!.ctaButton!!) {
            assertThat(text.orEmpty()).isEmpty()
            assertThat(onClick.single().navigate!!.link).isEqualTo(APP_SEE_MORE_LINK)
        }
    }

    @Test
    fun `convert treats mobile web as mobile for the shop all button like the sibling carousels`() {
        every { requestInformation.isWebMobile } returns true
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products).copy(showSeeMoreCta = true),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.ctaButton!!.text.orEmpty()).isEmpty()
    }

    @Test
    fun `convert has no shop all button when the carousel does not allow it`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(session = retailerSession()),
            carouselData(products).copy(showSeeMoreCta = false),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.ctaButton).isNull()
    }

    @Test
    fun `convert puts the shop all link on the layout element for the legacy endpoint`() {
        val products = products()
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products).copy(showSeeMoreCta = true),
            TileBatch.EMPTY,
        ).single()

        assertThat(component.layoutElement!!.ctaLink).isEqualTo(SEE_MORE_LINK)
        assertThat(component.layoutElement!!.ctaText).isEqualTo(SHOP_ALL)
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips retrieval when the third carousel is not on the feed page`() {
        val context = feedContext()
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = 5_000L))).isNull()
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces retrieves recommendations when the third carousel collapses onto the feed page`() {
        val context = feedContext()
        stubCarousel()

        val data = recommender.produces(context, feedGate(catalogTotal = 18L))
            as BrandPagePopularWithStoresLikeYoursUpdatedData

        assertThat(data.recommenderClassName).isEqualTo("BrandPagePopularWithStoresLikeYoursSduiRecommender")
        assertThat(data.mainText).isEqualTo("Popular with stores like yours")
    }

    private fun feedContext(): LayoutCompilerContext {
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true) {
            every { getPageTemplate(any()) } returns mockk {
                every { orderedRecommenderClassNames(any()) } returns
                    listOf("BrandPagePopularWithStoresLikeYoursSduiRecommender")
            }
        }
        return compilerContext(session = retailerSession())
            .setLayoutCompiler(feedCompiler)
            .setPageNumber(1)
            .setPageSize(60)
    }

    private fun enableRenderableTile() {
        resolvedAdaptor = renderableTileAdaptor
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun seeMoreCta(link: String): PslySeeMoreCtaBuilder.Cta = PslySeeMoreCtaBuilder.Cta(text = SHOP_ALL, link = link)

    private fun ctaButton(link: String, label: String): SDUIButton = SDUIButton(
        button = ButtonUIElement(label = label),
        onClick = listOf(Action(navigate = NavigateAction(link = link))),
        loggingData = ElementLoggingData(),
    )

    private fun products(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun carouselData(
        recoveryKeys: List<ProductForEnrichment>,
        settingToAssignOnClientView: String? = null,
    ): BrandPagePopularWithStoresLikeYoursUpdatedData =
        BrandPagePopularWithStoresLikeYoursUpdatedData(
            recommenderClassName = "BrandPagePopularWithStoresLikeYoursSduiRecommender",
            onClickEventName = "brand_page_popular_with_stores_like_yours_gst",
            mainText = "Popular with stores like yours",
            recoveryKeys = recoveryKeys,
            settingToAssignOnClientView = settingToAssignOnClientView,
        )

    private fun batchRecovering(
        products: List<ProductForEnrichment>,
        brand: LeanProductTile.Brand? = null,
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns enrichedTiles(products, brand)
        return batch
    }

    private fun enrichedTiles(
        products: List<ProductForEnrichment>,
        brand: LeanProductTile.Brand?,
    ): Map<ProductForEnrichment, EnrichedProductTile> = products.associateWith { product ->
        EnrichedProductTile(
            productTile = ProductTileData(
                product = ProductTileData.Product(token = product.token.id, brandToken = brand?.token),
            ),
            brand = brand,
            quickAddProductTile = null,
        )
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(session: SessionData): UnimplementedLayoutCompilerContext {
        val contextRequestInformation = requestInformation
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = contextRequestInformation
        }.apply {
            setRequestId("test-request")
            setDisplayPage(BRAND_PAGE)
        }
    }

    private fun stubCarousel() {
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = null,
                displayPage = any(),
            )
        } returns PopularWithStoreLikeYourRecommendationService.Carousel(
            mainText = "Popular with stores like yours",
            onClickEventName = "brand_page_popular_with_stores_like_yours_gst",
            productTokens = productTokens,
            settingToAssignOnClientView = null,
            hiddenForExperiment = false,
            showSeeMoreCta = false,
            isPredictedGnn = false,
        )
    }
}
