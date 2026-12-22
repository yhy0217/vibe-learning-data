package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.product_based_collections.LeanProductBasedCollection
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopCollectionCarouselSduiProducerRecommenderTest {
    private val productPageMiniShopLayoutHelper = mockk<ProductPageMiniShopLayoutHelper>()
    private val collectionProductRanker = mockk<ProductPageMiniShopCollectionProductRanker>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val settings = mockk<Settings>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val capturedAdaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null

    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()
    private var controlEvaluations = 0

    init {
        // Default: request information not in scope, so the tile resolver renders the web preset.
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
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

    private val recommender = ProductPageMiniShopCollectionCarouselSduiProducerRecommender(
        productPageMiniShopLayoutHelper = productPageMiniShopLayoutHelper,
        collectionProductRanker = collectionProductRanker,
        shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        stringTranslator = stringTranslator,
        carouselCtaButtonResolver = RecommenderCarouselCtaButtonResolver(
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = sduiNavigationLinkResolver,
        ),
        settings = settings,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        layoutPlanProvider = layoutPlanProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val collectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
    private val collectionProductTokens = List(MINI_SHOP_CAROUSEL_MIN_PRODUCTS) { Token.generate<PRODUCT>() }
    private val tileBrand = LeanProductTile.Brand(token = brandToken.id, name = "Test Brand")

    @ParameterizedTest
    @EnumSource(MiniShopExposureCase::class)
    fun `modern and legacy collection conversion preserve exposure eligibility`(case: MiniShopExposureCase) {
        stubUrlFactory()
        stubPdpRedesign(enabled = false)
        val products = products(6)
        val data = collectionData(products, buyModeTreatment = case.treatment)
        val modern = recommender.convert(newContext(), data, stubBatch(products)).single()
        val legacy = recommender.convert(newContext().setConvertToLegacyLayoutElementComponents(true), data, TileBatch.EMPTY).single()

        assertThat(modern.onView.any { it.assignSetting?.settingName == PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name }).isEqualTo(case.exposed)
        assertThat(legacy.layoutElement!!.layoutElementDataAssignSettingsOnClientView.contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)).isEqualTo(case.exposed)
    }

    @Test
    fun `known treatment rejects a five-product collection before ranking`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        stubCollection(collectionProductTokens)

        assertThat(produce(treatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `finalAdjustment drops carousel when layout plan omits collection slot`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )
        val data = collectionData(products(6))

        assertThat(recommender.finalAdjustment(newContext(), data, listOf(data))).isNull()
    }

    @Test
    fun `finalAdjustment keeps only layout plan collection recovery keys`() {
        val data = collectionData(products(6))
        val kept = data.recoveryKeys.takeLast(2)
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(MiniShopSlot.COLLECTION to kept.map { it.token }),
            hasGrid = true,
            showBrandHeader = true,
        )

        val result = recommender.finalAdjustment(newContext(), data, listOf(data))!!

        assertThat(result.recoveryKeys).containsExactlyElementsOf(kept)
    }

    @Test
    fun `off-template collection never forces the decision`() {
        val context = newContext().setLayoutCompiler(MiniShopTestData.compilerWithoutMiniShop())

        assertThat(produce(context)).isNull()
        assertThat(controlEvaluations).isEqualTo(0)
    }

    @Test
    fun `known treatment keeps collection without checking the legacy bestseller gate`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        val tokens = List(6) { Token.generate<PRODUCT>() }
        stubCollection(tokens)
        every {
            collectionProductRanker.rank(
                sourceProductToken = productToken,
                collectionProductTokens = tokens,
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = MINI_SHOP_CAROUSEL_MAX_PRODUCTS,
                minProducts = 6,
                requestId = any(),
                sourceName = "more_from_brand.collection_carousel",
            )
        } returns tokens
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        val data = produce(treatment = buyModeTreatment, bestsellersTakeSlot = true)!!

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(tokens)
        assertThat(controlEvaluations).isEqualTo(0)
    }

    @Test
    fun `unknown treatment still cedes collection to the legacy bestseller gate`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        stubRankedCollection()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        assertThat(produce(treatment = buyModeTreatment, bestsellersTakeSlot = true)).isNull()
        assertThat(controlEvaluations).isEqualTo(1)
    }

    @Test
    fun `produces returns null when retailer session is missing`() {
        assertThat(produce(newContext(retailerToken = null))).isNull()
    }

    @Test
    fun `produces returns null when identifier-based productToken is missing`() {
        assertThat(produce(newContext(productToken = null))).isNull()
    }

    @Test
    fun `produces returns null when request is not a ProductPageLayoutRequest`() {
        assertThat(produce(newContext(request = BrandPageLayoutRequest()))).isNull()
    }

    @Test
    fun `produces returns null when brand is missing from context`() {
        assertThat(produce(newContext(brandToken = null))).isNull()
    }

    @Test
    fun `produces returns null when request id is missing`() {
        assertThat(produce(newContext(requestId = null))).isNull()
    }

    @Test
    fun `produces returns null when retailer token is missing from context`() {
        assertThat(produce(newContext(contextRetailerToken = null))).isNull()
    }

    @Test
    fun `produces returns null when no relevant collection is found`() {
        every {
            productPageMiniShopLayoutHelper.getRelevantCollection(any(), any())
        } returns null

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces returns null when the collection has fewer than the minimum products`() {
        stubCollection(List(MINI_SHOP_CAROUSEL_MIN_PRODUCTS - 1) { Token.generate<PRODUCT>() })

        assertThat(produce()).isNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `produces returns legacy collection data with ineligible or missing treatment`(missingTreatment: Boolean) {
        stubCollection(collectionProductTokens)
        every {
            collectionProductRanker.rank(
                sourceProductToken = productToken,
                collectionProductTokens = collectionProductTokens,
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = MINI_SHOP_CAROUSEL_MAX_PRODUCTS,
                minProducts = MINI_SHOP_CAROUSEL_MIN_PRODUCTS,
                requestId = any(),
                sourceName = "more_from_brand.collection_carousel",
            )
        } returns collectionProductTokens
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns true

        val data = produce(treatment = if (missingTreatment) null else BuyModePdpTreatment.Ineligible)!!

        assertThat(data.buyModeTreatment).isEqualTo(BuyModePdpTreatment.Ineligible)
        assertThat(data.recommenderClassName).isEqualTo("ProductPageMiniShopCollectionCarouselSduiProducerRecommender")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(
            collectionProductTokens,
        )
        assertThat(data.collectionToken).isEqualTo(collectionToken)
        assertThat(data.collectionName).isEqualTo("Starter Collection")
        assertThat(data.showVerticalImagery).isTrue()
    }

    @Test
    fun `produces sets showVerticalImagery to null when the checker returns false`() {
        stubRankedCollection()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        val data = produce()!!

        assertThat(data.showVerticalImagery).isNull()
    }

    @Test
    fun `produces returns null when the bestsellers carousel takes the slot`() {
        stubRankedCollection()
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false

        assertThat(produce(bestsellersTakeSlot = true)).isNull()
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        stubUrlFactory()
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns false

        assertThat(recommender.convert(newContext(), collectionData(), TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert builds a carousel component with expected name, brand info, and impression path`() {
        stubUrlFactory()
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns false
        val products = collectionProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products)

        val component = recommender.convert(newContext(), collectionData(products), batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.tiles).hasSize(products.size)
        assertThat(component.loggingData?.impressionPath).isEqualTo(
            "/api/product/$productToken/collection-carousel/${collectionToken.id}",
        )
    }

    @Test
    fun `convert keeps legacy tiles with the brand section suppressed when the renderable gate is off`() {
        stubUrlFactory()
        stubPdpRedesign(enabled = false)
        val products = collectionProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products, brand = tileBrand)

        val component = recommender.convert(newContext(), collectionData(products), batch).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productTile!!.variant).isEqualTo(EVALUATE_TILE)
            assertThat(tile.productTile!!.brandInfo).isNull()
        }
    }

    @Test
    fun `convert emits renderable tiles with the brand section suppressed when the renderable gate is on`() {
        enableRenderableTile()
        stubUrlFactory()
        stubPdpRedesign(enabled = false)
        val products = collectionProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products, brand = tileBrand)

        val component = recommender.convert(newContext(), collectionData(products), batch).single()

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(collectionProductTokens.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            // This is a single-brand mini shop, so includeBrandInfo = false must keep suppressing the per-tile
            // brand section on the renderable shape too.
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
        assertThat(capturedAdaptorContexts).allSatisfy { adaptorContext ->
            assertThat(adaptorContext.variant).isEqualTo(EVALUATE_TILE)
        }
    }

    /**
     * This recommender applies the PDP-redesign xLarge tiles-per-slide bump itself, on the carousel component rather
     * than on the tiles, so swapping the tile shape must leave the carousel chrome byte-identical.
     */
    @Test
    fun `convert keeps the carousel chrome including the pdp redesign tile width bump when the renderable gate is on`() {
        stubUrlFactory()
        stubPdpRedesign(enabled = true)
        val products = collectionProductTokens.map { ProductForEnrichment(token = it) }

        val legacy = recommender.convert(
            newContext(),
            collectionData(products),
            stubBatch(products, brand = tileBrand),
        ).single()

        enableRenderableTile()
        val renderable = recommender.convert(
            newContext(),
            collectionData(products),
            stubBatch(products, brand = tileBrand),
        ).single()

        assertThat(renderable.carouselComponent!!)
            .usingRecursiveComparison()
            .ignoringFields("tiles", "hashCode")
            .isEqualTo(legacy.carouselComponent!!)
        assertThat(renderable.carouselComponent!!.tiles).hasSameSizeAs(legacy.carouselComponent!!.tiles)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        stubUrlFactory()
        every {
            stringTranslator.get("layout.mini_brand_shop.collection_carousel.main_text", "Starter Collection")
        } returns "Shop Starter Collection"
        every { stringTranslator.get("layout.mini_brand_shop.collection_carousel.cta_text") } returns "View collection"
        val products = collectionProductTokens.map { ProductForEnrichment(token = it) }
        val batch = stubBatch(products = products)
        val context = newContext(request = ProductPageLayoutRequest(isSDUI = false))
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, collectionData(products), batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isNull()
        assertThat(layoutElement.mainText).isEqualTo("Shop Starter Collection")
        assertThat(layoutElement.onClickEventName).isEqualTo(MINI_BRAND_COLLECTION)
        assertThat(layoutElement.retailerIdentifier).isEqualTo(retailerToken.id)
        assertThat(layoutElement.ctaText).isEqualTo("View collection")
        assertThat(layoutElement.ctaLink).isEqualTo("https://faire.com/")
        assertThat(layoutElement.impressionPathOverride).isEqualTo(
            "/api/product/$productToken/collection-carousel/${collectionToken.id}",
        )
        assertThat(layoutElement.showVerticalImagery).isNull()
        assertThat(layoutElement.tokens).containsExactlyElementsOf(collectionProductTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductTile!!.product!!.token })
            .containsExactlyElementsOf(collectionProductTokens.map { it.id })
        assertThat(layoutElement.loggingData?.componentContainerDefinition).isNotNull()
    }

    private fun products(count: Int, prefix: String = "p"): List<ProductForEnrichment> =
        List(count) { ProductForEnrichment(token = "${prefix}_$it".toToken()) }

    private fun produce(
        context: LayoutCompilerContext = newContext(),
        treatment: BuyModePdpTreatment? = BuyModePdpTreatment.Ineligible,
        bestsellersTakeSlot: Boolean = false,
    ): ProductPageMiniShopCollectionCarouselSduiData? {
        val decision = MiniShopBestsellersDecision {
            controlEvaluations++
            if (bestsellersTakeSlot) BestsellerProducts(collectionProductTokens, postSlottingCandidateSetId = null) else null
        }
        return recommender.produces(context, treatment, decision) as ProductPageMiniShopCollectionCarouselSduiData?
    }

    private fun stubRankedCollection() {
        stubCollection(collectionProductTokens)
        every { collectionProductRanker.rank(any(), any(), any(), any(), any(), any(), any(), any()) } returns collectionProductTokens
    }

    private fun stubCollection(unfilteredProductTokens: List<Token<PRODUCT>>) {
        every {
            productPageMiniShopLayoutHelper.getRelevantCollection(any(), any())
        } returns LeanProductBasedCollection(
            token = collectionToken,
            name = "Starter Collection",
            unfilteredProductTokens = unfilteredProductTokens,
        )
    }

    private fun collectionData(
        products: List<ProductForEnrichment> = listOf(),
        buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): ProductPageMiniShopCollectionCarouselSduiData {
        return ProductPageMiniShopCollectionCarouselSduiData(
            buyModeTreatment = buyModeTreatment,
            recommenderClassName = "ProductPageMiniShopCollectionCarouselSduiProducerRecommender",
            recoveryKeys = products,
            collectionToken = collectionToken,
            collectionName = "Starter Collection",
            showVerticalImagery = null,
        )
    }

    private fun enableRenderableTile() {
        resolvedAdaptor = renderableTileAdaptor
    }

    private fun stubPdpRedesign(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns enabled
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productBasedCollectionPage(any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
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

    private fun newContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
        contextRetailerToken: Token<RETAILER>? = this.retailerToken,
        brandToken: Token<BRAND>? = this.brandToken,
        productToken: Token<PRODUCT>? = this.productToken,
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String? = "req-default",
        isMobileApp: Boolean = false,
        isWebMobile: Boolean = false,
    ): LayoutCompilerContext {
        val context = TestPdpLayoutCompilerContext(
            sessionRetailerToken = retailerToken,
            retailerTokenOptional = contextRetailerToken,
            requestIsMobileApp = isMobileApp,
            requestIsWebMobile = isWebMobile,
        )
        context.setBrand(brandToken?.let { LayoutBrand(token = it.id) })
        context.setRequest(request)
        if (productToken != null) {
            context.setIdentifier(productToken.id)
        }
        if (requestId != null) {
            context.setRequestId(requestId)
        }
        context.setPlatform(if (isMobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB)
        context.setDisplayPage(LayoutElement.DisplayPage.PRODUCT_PAGE)
        return context
    }

    private class TestPdpLayoutCompilerContext(
        sessionRetailerToken: Token<RETAILER>?,
        override val retailerTokenOptional: Token<RETAILER>?,
        requestIsMobileApp: Boolean,
        requestIsWebMobile: Boolean,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            sessionRetailerToken?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData

        override val requestInformation: RequestInformation = run {
            val info = mockk<RequestInformation>()
            every { info.isMobileApp } returns requestIsMobileApp
            every { info.isWebMobile } returns requestIsWebMobile
            info
        }
    }
}
