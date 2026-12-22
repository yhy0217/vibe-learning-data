package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toDateTime
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.OnClickEventNames.MINI_BRAND_BESTSELLERS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.scope.LegacyRenderingConfig.EVALUATE_BESTSELLERS_FOCUS
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private const val EXPLANATION = "Most reordered from this brand"
private val ASSIGN_ACTION = Action(assignSetting = AssignSettingAction(settingName = "PDP_REC_SUBTITLES_261105"))
private const val ORDER_ANCHOR_MILLIS = 1_000L

@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopBrandBestsellersSduiProducerRecommenderTest {
    private val miniShopBrandBestsellersCarouselGate = mockk<MiniShopBrandBestsellersCarouselGate>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val capturedAdaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }

    private var buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible
    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()
    private var bestsellerFetchCount = 0
    private var controlEvaluations = 0

    init {
        buyModeTreatment = BuyModePdpTreatment.Ineligible
        every { requestInformationProvider.getIfInScope() } returns null
        every {
            urlFactoryBuilderProvider.get().build(viewOnTheWeb = any()).tryParseAbsoluteUrl(any())
        } answers { firstArg<String>().toHttpUrlOrNull() }
        every { sduiNavigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every { stringTranslator.get("layout.mini_brand_shop.bestsellers_carousel.main_text") } returns "Bestsellers"
        every { stringTranslator.get("layout.mini_brand_shop.bestsellers_carousel.cta_text") } returns "Shop all"
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } answers { resolvedAdaptor }
        every { renderableTileAdaptor.adapt(any(), capture(capturedAdaptorContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(
                    brandToken = secondArg<RenderableProductTileAdaptorContext>().brand?.token,
                ),
            )
        }
    }

    private val recommender = ProductPageMiniShopBrandBestsellersSduiProducerRecommender(
        miniShopBrandBestsellersCarouselGate = miniShopBrandBestsellersCarouselGate,
        shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        stringTranslator = stringTranslator,
        carouselCtaButtonResolver = RecommenderCarouselCtaButtonResolver(
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = sduiNavigationLinkResolver,
        ),
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        recommendationSubtitleResolver = recommendationSubtitleResolver,
        layoutPlanProvider = layoutPlanProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productTokens = List(6) { Token.generate<PRODUCT>() }
    private val products = productTokens.map { ProductForEnrichment(token = it) }
    private val tileBrand = LeanProductTile.Brand(token = brandToken.id, name = "Test Brand")

    @Test
    fun `finalAdjustment drops carousel when layout plan omits journey slot`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )
        val data = buildUpdatedData(products)

        assertThat(recommender.finalAdjustment(newContext(), data, listOf(data))).isNull()
    }

    @Test
    fun `finalAdjustment keeps only layout plan journey recovery keys`() {
        val data = buildUpdatedData(products)
        val kept = data.recoveryKeys.takeLast(2)
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(MiniShopSlot.JOURNEY to kept.map { it.token }),
            hasGrid = true,
            showBrandHeader = true,
        )

        val result = recommender.finalAdjustment(newContext(), data, listOf(data))!!

        assertThat(result.recoveryKeys).containsExactlyElementsOf(kept)
    }

    @Test
    fun `off-template bestsellers never forces the decision or fetches treatment products`() {
        val context = newContext().setLayoutCompiler(MiniShopTestData.compilerWithoutMiniShop())
        stubBestsellerFetch()

        assertThat(produce(context)).isNull()
        assertThat(produce(context, BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand))).isNull()
        assertThat(controlEvaluations).isEqualTo(0)
        assertThat(bestsellerFetchCount).isEqualTo(0)
    }

    @Test
    fun `returning treatment suppresses bestsellers without fetching`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Returning(ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubBestsellerFetch()
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        assertThat(produce()).isNull()
        assertThat(controlEvaluations).isEqualTo(0)
        assertThat(bestsellerFetchCount).isEqualTo(0)
    }

    @Test
    fun `control retains the legacy bestseller gate kill behavior`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        stubBestsellerFetch()
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        assertThat(produce(takesSlot = false)).isNull()
        assertThat(bestsellerFetchCount).isEqualTo(0)
    }

    @Test
    fun `new-to-brand treatment fetches without the legacy gate`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        stubBestsellerFetch()
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        val data = produce(takesSlot = false)!!

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
        assertThat(controlEvaluations).isEqualTo(0)
        assertThat(bestsellerFetchCount).isEqualTo(1)
    }

    @Test
    fun `unknown treatment uses the legacy bestseller gate`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        val data = produce()!!

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `missing treatment uses legacy bestsellers without exposure`() {
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false
        val data = produce(treatment = null)!!
        val component = recommender.convert(newContext(), data, stubBatch(data.recoveryKeys)).single()
        assertThat(component.onView).isEmpty()
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
    }

    @Test
    fun `has correct badge request scope override`() {
        assertThat(recommender.config.badgeRenderingConfigOverride).isEqualTo(EVALUATE_BESTSELLERS_FOCUS)
    }

    @Test
    fun `produces returns null when request is not a ProductPageLayoutRequest`() {
        assertThat(produce(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `produces returns null when ProductPageLayoutRequest isSDUI is false`() {
        assertThat(produce(newContext(request = ProductPageLayoutRequest(isSDUI = false)))).isNull()
    }

    @Test
    fun `produces returns null when retailer token is missing`() {
        assertThat(produce(newContext(retailerToken = null))).isNull()
    }

    @Test
    fun `produces returns null when brand is missing from context`() {
        assertThat(produce(newContext(brandToken = null))).isNull()
    }

    @Test
    fun `produces returns null when the gate says the carousel does not take the slot`() {
        assertThat(produce(takesSlot = false)).isNull()
    }

    @Test
    fun `produces returns populated data when the gate says the carousel takes the slot`() {
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        val data = produce()!!

        assertThat(data.recommenderClassName).isEqualTo("ProductPageMiniShopBrandBestsellersSduiProducerRecommender")
        assertThat(data.recoveryKeys).containsExactlyElementsOf(
            products.map { it.copy(postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID) },
        )
        assertThat(data.onClickEventName).isEqualTo(MINI_BRAND_BESTSELLERS_CAROUSEL)
        assertThat(data.ctaLink).isEqualTo("https://faire.com/brand?filters=category%3ABestsellers")
        assertThat(data.showVerticalImagery).isNull()
    }

    @Test
    fun `produces sets showVerticalImagery when the brand uses vertical images`() {
        stubUrlFactory()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns true

        val data = produce()!!

        assertThat(data.showVerticalImagery).isTrue()
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = buildUpdatedData(products)

        assertThat(recommender.convert(newContext(), data, TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a carousel with title, cta, and tiles`() {
        val batch = stubBatch(products)
        val data = buildUpdatedData(products)

        val component = recommender.convert(newContext(), data, batch).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.title?.text).isEqualTo("Bestsellers")
        assertThat(carousel.tiles).hasSize(productTokens.size)
        assertThat(carousel.ctaButton?.text).isEqualTo("Shop all")
        assertThat(component.loggingData?.componentName).isEqualTo(MINI_BRAND_BESTSELLERS_CAROUSEL)
        assertThat(carousel.subTitle).isNull()
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert adds the explanation subtitle and assigns the experiment on view`() {
        every { stringTranslator.get("layout.mini_brand_shop.bestsellers_carousel.explanation") } returns EXPLANATION
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            secondArg<() -> String?>().invoke()
            RecommendationSubtitle(text = EXPLANATION, onView = listOf(ASSIGN_ACTION))
        }
        val batch = stubBatch(products)

        val component = recommender.convert(newContext(), buildUpdatedData(products), batch).single()

        assertThat(component.carouselComponent!!.subTitle!!.text).isEqualTo(EXPLANATION)
        assertThat(component.onView).containsExactly(ASSIGN_ACTION)
    }

    @Test
    fun `conversion preserves subtitle and Buy Mode assignments together`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        every { recommendationSubtitleResolver.resolve(any(), any()) } returns
            RecommendationSubtitle(text = EXPLANATION, onView = listOf(ASSIGN_ACTION))

        val component = recommender.convert(newContext(), buildUpdatedData(products), stubBatch(products)).single()

        assertThat(component.carouselComponent!!.subTitle!!.text).isEqualTo(EXPLANATION)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).containsExactly(
            "PDP_REC_SUBTITLES_261105",
            "PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106",
        )
    }

    @ParameterizedTest
    @MethodSource("treatmentsWithoutKnownBuyModeJourney")
    fun `convert omits the cta button on the mobile app without a known Buy Mode journey`(
        treatment: BuyModePdpTreatment,
    ) {
        buyModeTreatment = treatment
        val batch = stubBatch(products)
        val data = buildUpdatedData(products)

        val component = recommender.convert(newContext(platform = LayoutElement.Platform.APP), data, batch).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.ctaButton).isNull()
        assertThat(carousel.tiles).hasSize(productTokens.size)
    }

    @Test
    fun `convert emits an arrow cta without a trailing tile on the mobile app in Buy Mode treatment`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        val batch = stubBatch(products)
        val data = buildUpdatedData(products)

        val component = recommender.convert(newContext(platform = LayoutElement.Platform.APP), data, batch).single()

        MiniShopCarouselCtaAssertions.assertMobileArrowCtaWithoutTrailingTile(
            carousel = component.carouselComponent!!,
            expectedLink = data.ctaLink,
            expectedProductCount = productTokens.size,
        )
    }

    @Test
    fun `convert emits a text cta without a trailing tile on web in Buy Mode treatment`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        val batch = stubBatch(products)
        val data = buildUpdatedData(products)

        val component = recommender.convert(newContext(), data, batch).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.ctaButton?.text).isEqualTo("Shop all")
        assertThat(carousel.ctaButton?.onClick?.single()?.navigate?.link).isEqualTo(data.ctaLink)
        assertThat(carousel.tiles).hasSize(productTokens.size)
    }

    @Test
    fun `convert emits evaluate tiles without brand info when the renderable gate is off`() {
        val batch = stubBatch(products, brand = tileBrand)

        val component = recommender.convert(newContext(), buildUpdatedData(products), batch).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            with(tile.productTile!!) {
                assertThat(variant).isEqualTo(EVALUATE_TILE)
                assertThat(brandInfo).isNull()
            }
        }
    }

    @Test
    fun `convert emits renderable tiles with the evaluate variant and no brand info when the renderable gate is on`() {
        enableRenderableTile()
        val batch = stubBatch(products, brand = tileBrand)

        val component = recommender.convert(newContext(), buildUpdatedData(products), batch).single()

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
        assertThat(capturedAdaptorContexts).allSatisfy { adaptorContext ->
            assertThat(adaptorContext.variant).isEqualTo(EVALUATE_TILE)
        }
    }

    private fun buildUpdatedData(products: List<ProductForEnrichment>): BrandBestsellersUpdatedData =
        BrandBestsellersUpdatedData(
            buyModeTreatment = buyModeTreatment,
            recommenderClassName = "ProductPageMiniShopBrandBestsellersSduiProducerRecommender",
            recoveryKeys = products,
            ctaLink = "https://faire.com/brand?filters=category%3ABestsellers",
        )

    private fun produce(
        context: LayoutCompilerContext = newContext(),
        treatment: BuyModePdpTreatment? = buyModeTreatment,
        takesSlot: Boolean = true,
    ): BrandBestsellersUpdatedData? {
        val decision = MiniShopBestsellersDecision {
            controlEvaluations++
            if (takesSlot) BestsellerProducts(productTokens, POST_SLOTTING_CANDIDATE_SET_ID) else null
        }
        return recommender.produces(context, treatment, decision) as BrandBestsellersUpdatedData?
    }

    private fun stubBestsellerFetch() {
        every { miniShopBrandBestsellersCarouselGate.fetchBestsellerProducts(any()) } answers {
            bestsellerFetchCount++
            BestsellerProducts(productTokens, POST_SLOTTING_CANDIDATE_SET_ID)
        }
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPageWithBestsellers(brandToken) } returns
            HttpUrl.Builder()
                .scheme("https")
                .host("faire.com")
                .addPathSegment("brand")
                .addQueryParameter("filters", "category:Bestsellers")
                .build()
    }

    private fun stubBatch(
        products: List<ProductForEnrichment>,
        brand: LeanProductTile.Brand? = null,
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            products.associateWith { enrichedTileFor(it, brand) }
        return batch
    }

    private fun enrichedTileFor(
        rpc: ProductForEnrichment,
        brand: LeanProductTile.Brand? = null,
    ): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(
            product = ProductTileData.Product(token = rpc.token.id, brandToken = brand?.token),
        ),
        brand = brand,
        quickAddProductTile = null,
    )

    private fun enableRenderableTile() {
        resolvedAdaptor = renderableTileAdaptor
    }

    private fun newContext(
        request: Message<*, *> = ProductPageLayoutRequest(isSDUI = true),
        retailerToken: Token<RETAILER>? = this.retailerToken,
        brandToken: Token<BRAND>? = this.brandToken,
        platform: LayoutElement.Platform? = null,
    ): LayoutCompilerContext {
        val context = TestLayoutCompilerContext(retailerToken)
        context.setRequest(request)
        if (brandToken != null) {
            context.setBrand(LayoutBrand(token = brandToken.id, name = "Test Brand"))
        }
        if (platform != null) {
            context.setPlatform(platform)
        }
        context.setRequestId("req-default")
        return context
    }

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            retailerTokenOptional?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData
        override val retailer: LayoutRetailer? = retailerTokenOptional?.let { LayoutRetailer(token = it.id) }
    }

    companion object {
        @JvmStatic
        fun treatmentsWithoutKnownBuyModeJourney(): List<BuyModePdpTreatment> = listOf(
            BuyModePdpTreatment.Ineligible,
            BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand),
            BuyModePdpTreatment.Treatment(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)),
        )
    }
}
