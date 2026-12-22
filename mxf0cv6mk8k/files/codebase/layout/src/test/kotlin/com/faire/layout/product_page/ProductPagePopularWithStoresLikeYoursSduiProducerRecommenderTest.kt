package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toDateTime
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout.OnClickEventNames.GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.recommendations.sdui.PslyCarouselBuilder
import com.faire.layout.recommendations.sdui.PslySeeMoreCtaBuilder
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.PRODUCT_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

private const val COMPONENT_NAME = "product_page_$GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX"
private const val CAROUSEL_TITLE = "Popular with stores like yours"
private const val EXPLANATION = "Most ordered by similar stores recently"
private const val SEE_MORE_LINK = "/see-more?seeMoreType=6"
private const val SHOP_ALL = "Shop all"
private const val APP_SEE_MORE_LINK = "https://www.faire.com/see-more?seeMoreType=6&title=app"
private const val RETAILER_ORDER_ANCHOR_MILLIS = 1_000L
private const val SURVEY_COMPONENT_NAME = "product_page_popular_with_stores_like_yours_sqst"
private const val PSLY_SETTING_NAME = "test_setting"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPagePopularWithStoresLikeYoursSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val popularWithStoreLikeYourRecommendationService = mockk<PopularWithStoreLikeYourRecommendationService>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val seeMoreCtaBuilder = mockk<PslySeeMoreCtaBuilder>()
    private val requestInformation = mockk<RequestInformation>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private var renderableGateReads = 0
    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }

    private val recommender = ProductPagePopularWithStoresLikeYoursSduiProducerRecommender(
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
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
        recommendationSubtitleResolver = recommendationSubtitleResolver,
        stringTranslator = stringTranslator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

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
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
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
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(
                    brandToken = secondArg<RenderableProductTileAdaptorContext>().brand?.token,
                ),
            )
        }
    }

    @Test
    fun `new-to-brand control retains carousel data`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
    }

    @Test
    fun `returning control retains carousel data`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(
            BuyModeJourney.Returning(RETAILER_ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
    }

    @Test
    fun `new-to-brand control retains survey store-type carousel data`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        stubCarousel(onClickEventName = SURVEY_COMPONENT_NAME)

        val data = producedData(treatment = buyModeTreatment)

        assertThat(data.onClickEventName).isEqualTo(SURVEY_COMPONENT_NAME)
    }

    @Test
    fun `returning control retains survey store-type carousel data`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(
            BuyModeJourney.Returning(RETAILER_ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubCarousel(onClickEventName = SURVEY_COMPONENT_NAME)

        val data = producedData(treatment = buyModeTreatment)

        assertThat(data.onClickEventName).isEqualTo(SURVEY_COMPONENT_NAME)
    }

    @Test
    fun `control renders the carousel with Buy Mode assignment on view`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        stubUrlFactory()
        stubCarousel()
        val data = producedData(buyModeTreatment)

        val component = recommender.convert(compilerContext(), data, batchRecovering(data.recoveryKeys)).single()

        BuyModePdpExposureAssertions.assertAssignedOnView(component)
    }

    @Test
    fun `unknown treatment retains carousel data without assignment on view`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        stubCarousel()
        stubUrlFactory()
        val products = products()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
        val component = recommender.convert(compilerContext(), carouselData(products, buyModeTreatment = buyModeTreatment), batchRecovering(products)).single()

        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `known new-to-brand treatment suppresses before recommendation retrieval`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        stubCarousel()
        val retrievals = forbidCarouselRetrieval()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals.get()).isEqualTo(0)
    }

    @Test
    fun `missing shared treatment retains legacy carousel without exposure`() {
        stubCarousel()
        stubUrlFactory()
        val data = recommender.produces(compilerContext(), buyModeTreatment = null) as ProductPagePopularWithStoresLikeYoursSduiUpdatedData
        val component = recommender.convert(compilerContext(), data, batchRecovering(data.recoveryKeys)).single()
        assertThat(component.onView).isEmpty()
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
    }

    @Test
    fun `known returning treatment suppresses before recommendation retrieval`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Returning(RETAILER_ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubCarousel()
        val retrievals = forbidCarouselRetrieval()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals.get()).isEqualTo(0)
    }

    @Test
    fun `produces returns null when session data is not a retailer session`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null

        assertThat(recommender.produces(compilerContext(session = session), buyModeTreatment = BuyModePdpTreatment.Ineligible)).isNull()
    }

    @Test
    fun `produces returns null when the product page has no identifier`() {
        stubCarousel()

        assertThat(recommender.produces(compilerContext(identifier = null), buyModeTreatment = BuyModePdpTreatment.Ineligible)).isNull()
    }

    @Test
    fun `produces returns null when the service returns no carousel`() {
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = currentProductToken,
                displayPage = PRODUCT_PAGE,
            )
        } returns null

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = BuyModePdpTreatment.Ineligible)).isNull()
    }

    @Test
    fun `produces excludes the current product by passing it to the shared service`() {
        stubCarousel()

        val data = producedData()

        assertThat(data.recommenderClassName)
            .isEqualTo("ProductPagePopularWithStoresLikeYoursSduiProducerRecommender")
        assertThat(data.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `produces carries the see-more flag from the shared service`() {
        stubCarousel()

        val data = producedData()

        assertThat(data.showSeeMoreCta).isTrue()
    }

    @Test
    fun `finalAdjustment suppresses the carousel when the insider discount carousel is present`() {
        val insiderDiscountData = LayoutElementRecommenderData(
            layoutElement = LayoutElement(onClickEventName = "web_insider_discount_products"),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = "ProductPageInsiderDiscountSduiProducerRecommender",
        )
        val ownData = carouselData(products())

        assertThat(
            recommender.finalAdjustment(
                context = compilerContext(),
                ownData = ownData,
                allRecommenderData = listOf(ownData, insiderDiscountData),
            ),
        ).isNull()
    }

    @Test
    fun `finalAdjustment keeps the carousel when the insider discount carousel is absent`() {
        val ownData = carouselData(products())

        assertThat(
            recommender.finalAdjustment(
                context = compilerContext(),
                ownData = ownData,
                allRecommenderData = listOf(ownData),
            ),
        ).isEqualTo(ownData)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val components = recommender.convert(compilerContext(), carouselData(products()), TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the product-page chrome`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.title?.text).isEqualTo(CAROUSEL_TITLE)
        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        // The legacy product-page converter leaves tile spacing unset.
        assertThat(component.carouselComponent!!.style?.tileSpacing).isNull()
        assertThat(component.carouselComponent!!.style?.responsiveTileSpacing).isNull()
        with(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!) {
            assertThat(mobileAndAbove).isEqualTo(2.25f)
            assertThat(tabletAndAbove).isEqualTo(4.25f)
            assertThat(desktopAndAbove).isEqualTo(5f)
            assertThat(xLargeAndAbove).isNull()
        }
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.carouselComponent!!.subTitle).isNull()
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert adds the explanation subtitle and assigns the experiment after the existing settings on view`() {
        stubUrlFactory()
        val products = products()
        val explanationAssign = Action(assignSetting = AssignSettingAction(settingName = PDP_REC_SUBTITLES_261105.name))
        every {
            stringTranslator.get("layout.api.popular_with_stores_like_yours_carousel.explanation")
        } returns EXPLANATION
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            secondArg<() -> String?>().invoke()
            RecommendationSubtitle(text = EXPLANATION, onView = listOf(explanationAssign))
        }

        val component = recommender.convert(
            compilerContext(),
            carouselData(products, settingToAssignOnClientView = "test_setting"),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.subTitle!!.text).isEqualTo(EXPLANATION)
        assertThat(component.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = "test_setting")),
            explanationAssign,
        )
    }

    @Test
    fun `convert skips the explanation subtitle and its experiment for predicted GNN recommendations`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products, settingToAssignOnClientView = "test_setting", isPredictedGnn = true),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.subTitle).isNull()
        assertThat(component.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = "test_setting")),
        )
        verify(exactly = 0) { recommendationSubtitleResolver.resolve(any(), any()) }
    }

    @Test
    fun `convert attaches an assign-setting action on view for the settings to assign`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products, settingToAssignOnClientView = "test_setting"),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.onView)
            .containsExactly(Action(assignSetting = AssignSettingAction(settingName = "test_setting")))
    }

    @Test
    fun `convert carries the settings to assign on view on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products, settingToAssignOnClientView = "test_setting"),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView)
            .containsExactly("test_setting")
    }

    @Test
    fun `produces marks the data as a no-op placeholder when the service returns a placeholder carousel`() {
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = currentProductToken,
                displayPage = PRODUCT_PAGE,
            )
        } returns PopularWithStoreLikeYourRecommendationService.Carousel(
            mainText = CAROUSEL_TITLE,
            onClickEventName = COMPONENT_NAME,
            productTokens = listOf(),
            settingToAssignOnClientView = "test_setting",
            hiddenForExperiment = true,
            showSeeMoreCta = false,
            isPredictedGnn = false,
        )

        val data = producedData()

        assertThat(data.type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
        assertThat(data.recoveryKeys).isEmpty()
        assertThat(data.settingToAssignOnClientView).isEqualTo("test_setting")
    }

    @Test
    fun `convert emits an invisible spacer carrying the assign-setting action for a placeholder`() {
        val data = carouselData(listOf(), settingToAssignOnClientView = "test_setting")
            .copy(hiddenForExperiment = true)

        val component = recommender.convert(compilerContext(), data, TileBatch.EMPTY).single()

        assertThat(component.spacerComponent)
            .isEqualTo(SDUISpacerComponentFactory.buildSpacer(SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing))
        assertThat(component.carouselComponent).isNull()
        assertThat(component.loggingData!!.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.onView)
            .containsExactly(Action(assignSetting = AssignSettingAction(settingName = "test_setting")))
    }

    @Test
    fun `convert emits a no-op layout element carrying the setting on the legacy endpoint for a placeholder`() {
        val data = carouselData(listOf(), settingToAssignOnClientView = "test_setting")
            .copy(hiddenForExperiment = true)
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.layoutElement!!.type).isEqualTo(NO_OP_LAYOUT_ELEMENT)
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView)
            .containsExactly("test_setting")
    }

    @Test
    fun `convert emits nothing for a placeholder without a setting to assign`() {
        val data = carouselData(listOf()).copy(hiddenForExperiment = true)

        assertThat(recommender.convert(compilerContext(), data, TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert shows six xLarge tiles per slide in the carousel tile parity treatment`() {
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns true
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.style?.tileSpacing).isNull()
        with(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!) {
            assertThat(desktopAndAbove).isEqualTo(5f)
            assertThat(xLargeAndAbove).isEqualTo(6f)
        }
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert renders edge-to-edge standard-width tiles on the mobile app`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val products = products()
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            enrichedTiles(products, brand).entries.reversed().associate { it.key to it.value }

        val component = recommender.convert(compilerContext(), carouselData(products), batch).single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert keeps legacy tiles carrying per-tile brand info when the renderable gate is off`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile!!.brand!!.token).isEqualTo(brand.token)
        }
    }

    @Test
    fun `convert emits renderable tiles when the renderable gate is on`() {
        resolvedAdaptor = renderableTileAdaptor
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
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
    fun `convert keeps the carousel chrome when the renderable gate is on`() {
        stubUrlFactory()
        val products = products()
        val legacyComponent = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        resolvedAdaptor = renderableTileAdaptor
        val renderableComponent = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(renderableComponent.carouselComponent!!.title).isEqualTo(legacyComponent.carouselComponent!!.title)
        assertThat(renderableComponent.carouselComponent!!.style).isEqualTo(legacyComponent.carouselComponent!!.style)
        assertThat(renderableComponent.style).isEqualTo(legacyComponent.style)
        assertThat(renderableComponent.loggingData).isEqualTo(legacyComponent.loggingData)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(PRODUCT_PAGE)
        assertThat(layoutElement.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(layoutElement.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(layoutElement.loggingData?.componentContainerDefinition).isEqualTo(
            ComponentContainerDefinition(
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = PRODUCT_POPULAR_WITH_STORES_LIKE_YOURS,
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
    fun `convert adds the shop all button to the carousel when the carousel allows it`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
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
            compilerContext(platform = LayoutElement.Platform.APP),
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
            compilerContext(),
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
            compilerContext(),
            carouselData(products).copy(showSeeMoreCta = false),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.ctaButton).isNull()
    }

    @Test
    fun `convert puts the shop all link on the layout element for the legacy endpoint`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products).copy(showSeeMoreCta = true),
            TileBatch.EMPTY,
        ).single()

        assertThat(component.layoutElement!!.ctaLink).isEqualTo(SEE_MORE_LINK)
        assertThat(component.layoutElement!!.ctaText).isEqualTo(SHOP_ALL)
    }

    @Test
    fun `convert stays on the legacy LayoutElement path without reading the renderable gate`() {
        resolvedAdaptor = renderableTileAdaptor
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.layoutElement).isNotNull()
        assertThat(renderableGateReads).isEqualTo(0)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    fun `legacy control carries Buy Mode assignment on view`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        assertLegacyBuyModeAssignment(buyModeTreatment)
    }

    @Test
    fun `legacy unknown treatment has no Buy Mode assignment on view`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        val products = products()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)
        val component = recommender.convert(context, carouselData(products, buyModeTreatment = buyModeTreatment), batchRecovering(products, brand)).single()
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    @Test
    fun `hidden control placeholder does not assign Buy Mode`() {
        assertHiddenModernPlaceholderAssignments(BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand))
    }

    @Test
    fun `hidden unknown placeholder does not assign Buy Mode`() {
        assertHiddenModernPlaceholderAssignments(
            BuyModePdpTreatment.Treatment(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)),
        )
    }

    @Test
    fun `hidden legacy control placeholder does not assign Buy Mode`() {
        assertHiddenLegacyPlaceholderAssignments(BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand))
    }

    @Test
    fun `hidden legacy unknown placeholder does not assign Buy Mode`() {
        assertHiddenLegacyPlaceholderAssignments(
            BuyModePdpTreatment.Treatment(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)),
        )
    }

    private fun hiddenPlaceholderData(treatment: BuyModePdpTreatment): ProductPagePopularWithStoresLikeYoursSduiUpdatedData {
        return carouselData(listOf(), settingToAssignOnClientView = PSLY_SETTING_NAME, buyModeTreatment = treatment)
            .copy(hiddenForExperiment = true)
    }

    private fun assertHiddenModernPlaceholderAssignments(treatment: BuyModePdpTreatment) {
        val component = recommender.convert(compilerContext(), hiddenPlaceholderData(treatment), TileBatch.EMPTY).single()
        val settingNames = assignedSettingNames(component)

        assertThat(settingNames).containsExactly(PSLY_SETTING_NAME)
    }

    private fun assertHiddenLegacyPlaceholderAssignments(treatment: BuyModePdpTreatment) {
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)
        val component = recommender.convert(context, hiddenPlaceholderData(treatment), TileBatch.EMPTY).single()
        val settingNames = assignedSettingNames(component)

        assertThat(settingNames).doesNotContain(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView).containsExactly(PSLY_SETTING_NAME)
    }

    private fun assertLegacyBuyModeAssignment(treatment: BuyModePdpTreatment) {
        val products = products()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products, buyModeTreatment = treatment), batchRecovering(products, brand)).single()

        BuyModePdpExposureAssertions.assertLegacyAssignedOnView(component)
    }

    private fun producedData(
        treatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): ProductPagePopularWithStoresLikeYoursSduiUpdatedData {
        return recommender.produces(
            context = compilerContext(),
            buyModeTreatment = treatment,
        ) as ProductPagePopularWithStoresLikeYoursSduiUpdatedData
    }

    private fun assignedSettingNames(component: Component): List<String> {
        return component.onView.mapNotNull { it.assignSetting?.settingName }
    }

    private fun stubCarousel(onClickEventName: String = COMPONENT_NAME) {
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = currentProductToken,
                displayPage = PRODUCT_PAGE,
            )
        } returns PopularWithStoreLikeYourRecommendationService.Carousel(
            mainText = CAROUSEL_TITLE,
            onClickEventName = onClickEventName,
            productTokens = productTokens,
            settingToAssignOnClientView = null,
            hiddenForExperiment = false,
            showSeeMoreCta = true,
            isPredictedGnn = false,
        )
    }

    private fun seeMoreCta(link: String): PslySeeMoreCtaBuilder.Cta = PslySeeMoreCtaBuilder.Cta(text = SHOP_ALL, link = link)

    private fun ctaButton(link: String, label: String): SDUIButton = SDUIButton(
        button = ButtonUIElement(label = label),
        onClick = listOf(Action(navigate = NavigateAction(link = link))),
        loggingData = ElementLoggingData(),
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

    private fun carouselData(
        recoveryKeys: List<ProductForEnrichment>,
        settingToAssignOnClientView: String? = null,
        isPredictedGnn: Boolean = false,
        buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): ProductPagePopularWithStoresLikeYoursSduiUpdatedData =
        ProductPagePopularWithStoresLikeYoursSduiUpdatedData(
            buyModeTreatment = buyModeTreatment,
            recommenderClassName = "ProductPagePopularWithStoresLikeYoursSduiProducerRecommender",
            onClickEventName = COMPONENT_NAME,
            mainText = CAROUSEL_TITLE,
            recoveryKeys = recoveryKeys,
            settingToAssignOnClientView = settingToAssignOnClientView,
            isPredictedGnn = isPredictedGnn,
        )

    private fun forbidCarouselRetrieval(): AtomicInteger {
        val retrievals = AtomicInteger()
        every {
            popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                currentProductToken = currentProductToken,
                displayPage = PRODUCT_PAGE,
            )
        } answers {
            retrievals.incrementAndGet()
            error("must not be called")
        }
        return retrievals
    }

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

    private fun compilerContext(
        session: SessionData = retailerSession(),
        identifier: String? = currentProductToken.id,
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): UnimplementedLayoutCompilerContext {
        val contextRequestInformation = requestInformation
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = contextRequestInformation
        }.apply {
            setRequestId("test-request")
            setDisplayPage(PRODUCT_PAGE)
            setPlatform(platform)
            identifier?.let { setIdentifier(it) }
        }
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }
}
