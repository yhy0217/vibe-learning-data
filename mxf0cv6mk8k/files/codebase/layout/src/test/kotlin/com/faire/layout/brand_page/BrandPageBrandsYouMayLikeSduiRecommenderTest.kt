package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Stage
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileResolver
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileServing
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandTile
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val NO_REFERRAL_TILE = Result.success(BrandPageReferralTileServing.NONE)
private val NO_PRODUCTS = Result.success(BrandPageBrandsYouMayLikeProducts.NONE)

@TagProductArea(ProductArea.BRAND_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class BrandPageBrandsYouMayLikeSduiRecommenderTest {
    private val brandsYouMayLikeRecommendationService = mockk<BrandsYouMayLikeRecommendationService>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val settings = mockk<Settings>()
    private val immersiveBrandTilesBuilder = mockk<BrandPageImmersiveBrandTilesBuilder>()

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns false
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every { impressionsRecorder.populateImpressionIdsForBrandTiles(any()) } answers {
            firstArg<Collection<BrandTile>>().toList()
        }
    }

    private val brandTileResolver = RecommenderBrandTileResolver(
        requestInformationProvider = requestInformationProvider,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationResolver = sduiNavigationLinkResolver,
    )

    private val recommendationProducer = BrandPageBrandsYouMayLikeRecommendationProducer(
        brandsYouMayLikeRecommendationService = brandsYouMayLikeRecommendationService,
        requestInformationProvider = requestInformationProvider,
    )

    private val withProductsRecommendationProducer = BrandPageBrandsYouMayLikeWithProductsRecommendationProducer(
        brandsYouMayLikeRecommendationService = brandsYouMayLikeRecommendationService,
        requestInformationProvider = requestInformationProvider,
    )

    private val recommender = BrandPageBrandsYouMayLikeSduiRecommender(
        brandCarouselBuilder = RecommenderBrandCarouselBuilderTestFactory.create(brandTileResolver),
        immersiveBrandTilesBuilder = immersiveBrandTilesBuilder,
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        impressionsRecorder = impressionsRecorder,
        stringTranslator = stringTranslator,
        brandPageReferralTileResolver = BrandPageReferralTileResolver(
            sduiReferralPromptTileFactory = mockk(),
            referralTileDecisionRecorder = mockk(),
            referralTileImageSelector = mockk(),
        ),
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandTokens = List(5) { Token.generate<BRAND>() }

    @Test
    fun `produces returns null when service returns no recommendation`() {
        val context = compilerContext(session = retailerSession())
        stubSearches(context, classic = null, withProducts = null)

        assertThat(produce(context, BrandPageCarouselGate.TemplateOnly)).isNull()
    }

    @Test
    fun `produces returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        stubSearches(context, classic = recommendation(brandTokens), withProducts = recommendation(brandTokens))

        assertThat(produce(context, BrandPageCarouselGate.TemplateOnly)).isEqualTo(expectedUpdatedData())
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = "BrandPageBrandsYouMayLikeSduiRecommender",
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the supplied title and logging`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverBrandTiles(brandTokens) } returns brandTokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }

        val data = BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = "BrandPageBrandsYouMayLikeSduiRecommender",
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )

        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"

        val component = recommender.convert(compilerContext(session = retailerSession()), data, batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Brands you might like")
        assertThat(component.loggingData?.componentName).isEqualTo("web_brand_screen_similar_brands_carousel")
        assertThat(component.carouselComponent!!.tiles).hasSize(brandTokens.size)
        assertThat(component.style?.backgroundColor).isNull()
    }

    @Test
    fun `convert builds an enriched carousel LayoutElement component on the legacy endpoint path`() {
        val tilesByToken = brandTokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }
        val batch = mockk<TileBatch>()
        every { batch.recoverBrandTiles(brandTokens) } returns tilesByToken

        val data = BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = "BrandPageBrandsYouMayLikeSduiRecommender",
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)
            .setPlatform(LayoutElement.Platform.WEB)

        val component = recommender.convert(context, data, batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.mainText).isEqualTo("Brands you might like")
        assertThat(layoutElement.onClickEventName).isEqualTo("web_brand_screen_similar_brands_carousel")
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrandPageBrandsYouMayLikeSduiRecommender")
        assertThat(layoutElement.tokens).containsExactlyElementsOf(brandTokens.map { it.id })
        // The legacy recommender never populated these fields, so they must stay null on the legacy
        // endpoint path even though the shared builder derives them from the context by default.
        assertThat(layoutElement.platform).isNull()
        assertThat(layoutElement.retailerIdentifier).isNull()
        assertThat(layoutElement.layoutElementData.map { it.brandTile!!.token })
            .containsExactlyElementsOf(brandTokens.map { it.id })
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val data = BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = "BrandPageBrandsYouMayLikeSduiRecommender",
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(brandTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips recommendation retrieval when the first carousel is not on the feed page`() {
        val context = feedContext()
        stubRecommendation(context)

        assertThat(produce(context, feedGate(catalogTotal = 5_000L))).isNull()
        verify(exactly = 0) { brandsYouMayLikeRecommendationService.resolveRecommendation(any(), any(), any(), any()) }
    }

    @Test
    fun `produces retrieves recommendations on the control compiler regardless of feed placement`() {
        val context = compilerContext(session = retailerSession())
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageLayoutCompiler>())
            .setPageNumber(1)
            .setPageSize(60)
        stubRecommendation(context)

        assertThat(produce(context, BrandPageCarouselGate.TemplateOnly)).isEqualTo(expectedUpdatedData())
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces retrieves recommendations when the first carousel collapses onto the feed page`() {
        val context = feedContext()
        stubRecommendation(context)

        assertThat(produce(context, feedGate(catalogTotal = 18L))).isEqualTo(expectedUpdatedData())
    }

    @Test
    fun `control runs both searches and renders only the existing search's brands`() {
        val context = compilerContext(session = retailerSession())
        val classicTokens = brandTokens.take(4)
        stubSearches(
            context,
            classic = recommendation(classicTokens),
            withProducts = recommendation(brandTokens.drop(2)),
        )

        val data = produce(context, BrandPageCarouselGate.TemplateOnly) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(classicTokens)
        assertThat(data.assignsExperiment).isTrue()
        verify(exactly = 1) { brandsYouMayLikeRecommendationService.resolveRecommendation(context, "web", any(), false) }
        verify(exactly = 1) { brandsYouMayLikeRecommendationService.resolveRecommendation(context, "web", any(), true) }
    }

    @Test
    fun `treatment runs both searches and renders only the with-products search's brands`() {
        val context = compilerContext(session = retailerSession())
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true
        val withProductsTokens = brandTokens.drop(2)
        stubSearches(
            context,
            classic = recommendation(brandTokens.take(4)),
            withProducts = recommendation(withProductsTokens),
        )

        val data = produce(context, BrandPageCarouselGate.TemplateOnly) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(withProductsTokens)
        assertThat(data.assignsExperiment).isTrue()
        verify(exactly = 1) { brandsYouMayLikeRecommendationService.resolveRecommendation(context, "web", any(), false) }
        verify(exactly = 1) { brandsYouMayLikeRecommendationService.resolveRecommendation(context, "web", any(), true) }
    }

    @Test
    fun `control shows the classic carousel without bucketing when the with-products search has no recommendation`() {
        val context = compilerContext(session = retailerSession())
        stubSearches(context, classic = recommendation(brandTokens), withProducts = null)

        val data = produce(context, BrandPageCarouselGate.TemplateOnly) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
        assertThat(data.assignsExperiment).isFalse()
    }

    @Test
    fun `treatment shows the immersive carousel without bucketing when the existing search has no recommendation`() {
        val context = compilerContext(session = retailerSession())
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true
        stubSearches(context, classic = null, withProducts = recommendation(brandTokens))

        val data = produce(context, BrandPageCarouselGate.TemplateOnly) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
        assertThat(data.assignsExperiment).isFalse()
    }

    @Test
    fun `control hides the module when the existing search has no recommendation`() {
        val context = compilerContext(session = retailerSession())
        stubSearches(context, classic = null, withProducts = recommendation(brandTokens))

        assertThat(produce(context, BrandPageCarouselGate.TemplateOnly)).isNull()
    }

    @Test
    fun `treatment hides the module when the with-products search has no recommendation`() {
        val context = compilerContext(session = retailerSession())
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true
        stubSearches(context, classic = recommendation(brandTokens), withProducts = null)

        assertThat(produce(context, BrandPageCarouselGate.TemplateOnly)).isNull()
    }

    @Test
    fun `hydrated products are carried on the updated data`() {
        val products = BrandPageBrandsYouMayLikeProducts(
            productsByBrand = mapOf(),
            hydratedProducts = mapOf(Token.generate<PRODUCT>() to LeanProductTile()),
        )
        val recommendation = BrandsYouMayLikeRecommendationService.Recommendation(
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            brandTokens = brandTokens,
        )

        val updatedData = recommender.toUpdatedData(
            recommendation = recommendation,
            assignsExperiment = true,
            referralTile = NO_REFERRAL_TILE,
            products = Result.success(products),
        )

        assertThat(updatedData!!.products).isEqualTo(products)
    }

    @Test
    fun `convert hides the carousel when fewer than five immersive tiles remain`() {
        val data = immersiveData()
        every { immersiveBrandTilesBuilder.buildTiles(any(), data, any()) } returns immersiveTiles(count = 4)

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric)
            .withLabels(
                Labels.STAGE withValue Stage.TILE_BUILDING,
                Labels.ASSIGNS_EXPERIMENT withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `convert replaces a carousel dropped below the minimum with an invisible spacer that assigns the experiment`() {
        val data = immersiveData().copy(assignsExperiment = true)
        every { immersiveBrandTilesBuilder.buildTiles(any(), data, any()) } returns immersiveTiles(count = 4)

        val component = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = IMMERSIVE_BRAND_TILE_BYML_XP_261124.name)),
        )
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric)
            .withLabels(
                Labels.STAGE withValue Stage.TILE_BUILDING,
                Labels.ASSIGNS_EXPERIMENT withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `convert builds the carousel from immersive tiles when products are present`() {
        val data = immersiveData()
        val tiles = immersiveTiles(count = 5)
        every { immersiveBrandTilesBuilder.buildTiles(any(), data, any()) } returns tiles
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"

        val component = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY).single()

        assertThat(component.carouselComponent!!.tiles).isEqualTo(tiles)
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `convert honors the request's minimum similar brands for immersive tiles`() {
        val data = immersiveData()
        every { immersiveBrandTilesBuilder.buildTiles(any(), data, any()) } returns immersiveTiles(count = 2)
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"
        val context = compilerContext(session = retailerSession()).apply {
            setRequest(BrandPageLayoutRequest(minimumSimilarBrands = 2))
        }

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.carouselComponent!!.tiles).hasSize(2)
    }

    private fun immersiveData(): BrandPageBrandsYouMayLikeUpdatedData {
        return BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
            products = BrandPageBrandsYouMayLikeProducts(
                productsByBrand = mapOf(
                    brandTokens.first() to listOf(RecommendedProduct(productToken = Token.generate<PRODUCT>(), image = null)),
                ),
                hydratedProducts = mapOf(),
            ),
        )
    }

    private fun immersiveTiles(count: Int): List<Tile> {
        return List(count) { Tile() }
    }

    @Test
    fun `failed product hydration drops the carousel`() {
        val context = compilerContext(session = retailerSession())

        val produced = recommender.produces(
            context,
            BrandPageCarouselGate.TemplateOnly,
            Result.success(BrandPageBrandsYouMayLikeRecommendation(recommendation(brandTokens))),
            Result.success(BrandPageBrandsYouMayLikeWithProductsRecommendation(recommendation(brandTokens))),
            NO_REFERRAL_TILE,
            Result.failure(IllegalStateException("hydration down")),
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `a failed with-products search shows control without bucketing`() {
        val context = compilerContext(session = retailerSession())

        val produced = recommender.produces(
            context,
            BrandPageCarouselGate.TemplateOnly,
            Result.success(BrandPageBrandsYouMayLikeRecommendation(recommendation(brandTokens))),
            Result.failure(IllegalStateException("search down")),
            NO_REFERRAL_TILE,
            NO_PRODUCTS,
        ) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(produced.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
        assertThat(produced.assignsExperiment).isFalse()
    }

    @Test
    fun `a failed with-products search drops the treatment carousel through the failure isolator`() {
        val context = compilerContext(session = retailerSession())
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true

        val produced = recommender.produces(
            context,
            BrandPageCarouselGate.TemplateOnly,
            Result.success(BrandPageBrandsYouMayLikeRecommendation(recommendation(brandTokens))),
            Result.failure(IllegalStateException("search down")),
            NO_REFERRAL_TILE,
            NO_PRODUCTS,
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `a failed existing search drops the control carousel through the failure isolator`() {
        val context = compilerContext(session = retailerSession())

        val produced = recommender.produces(
            context,
            BrandPageCarouselGate.TemplateOnly,
            Result.failure(IllegalStateException("search down")),
            Result.success(BrandPageBrandsYouMayLikeWithProductsRecommendation(recommendation(brandTokens))),
            NO_REFERRAL_TILE,
            NO_PRODUCTS,
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `legacy requests stay on the existing search without bucketing`() {
        val context = compilerContext(session = retailerSession()).setConvertToLegacyLayoutElementComponents(true)
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true
        stubSearches(context, classic = recommendation(brandTokens.take(4)), withProducts = recommendation(brandTokens))

        val data = produce(context, BrandPageCarouselGate.TemplateOnly) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens.take(4))
        assertThat(data.assignsExperiment).isFalse()
        verify(exactly = 0) { brandsYouMayLikeRecommendationService.resolveRecommendation(context, "web", any(), true) }
    }

    @Test
    fun `a failed existing search shows treatment without bucketing`() {
        val context = compilerContext(session = retailerSession())
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true

        val produced = recommender.produces(
            context,
            BrandPageCarouselGate.TemplateOnly,
            Result.failure(IllegalStateException("search down")),
            Result.success(BrandPageBrandsYouMayLikeWithProductsRecommendation(recommendation(brandTokens))),
            NO_REFERRAL_TILE,
            NO_PRODUCTS,
        ) as BrandPageBrandsYouMayLikeUpdatedData

        assertThat(produced.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
        assertThat(produced.assignsExperiment).isFalse()
    }

    @Test
    fun `convert assigns the experiment on carousel view only when both searches passed`() {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverBrandTiles(brandTokens) } returns brandTokens.associateWith { token ->
            EnrichedBrandTile(brandTile = BrandTile(token = token.id), layoutBrand = null, reviewSummary = null)
        }
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you might like"
        val context = compilerContext(session = retailerSession())
        val data = BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )
        val assignExperiment = Action(
            assignSetting = AssignSettingAction(settingName = IMMERSIVE_BRAND_TILE_BYML_XP_261124.name),
        )

        val bucketed = recommender.convert(context, data.copy(assignsExperiment = true), batch).single()
        val notBucketed = recommender.convert(context, data.copy(assignsExperiment = false), batch).single()

        assertThat(bucketed.onView).contains(assignExperiment)
        assertThat(notBucketed.onView).doesNotContain(assignExperiment)
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces evaluates earlier carousels on page 3 to keep compacted placement stable`() {
        val context = feedContext().setPageNumber(3)
        stubRecommendation(context)

        assertThat(produce(context, feedGate(catalogTotal = 219L))).isEqualTo(expectedUpdatedData())
    }

    private fun produce(context: LayoutCompilerContext, carouselGate: BrandPageCarouselGate): RecommenderData? {
        return recommender.produces(
            context,
            carouselGate,
            runCatching { recommendationProducer.produces(context, carouselGate) },
            runCatching { withProductsRecommendationProducer.produces(context, carouselGate) },
            NO_REFERRAL_TILE,
            NO_PRODUCTS,
        )
    }

    private fun feedContext(): LayoutCompilerContext {
        return compilerContext(session = retailerSession())
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageFeedLayoutCompiler>())
            .setPageNumber(1)
            .setPageSize(60)
    }

    private inline fun <reified T : LayoutCompiler<*>> compilerIncludingRecommender(): T = mockk(relaxed = true) {
        every { getPageTemplate(any()) } returns mockk {
            every { orderedRecommenderClassNames(any()) } returns listOf(RECOMMENDER_CLASS_NAME)
        }
    }

    private fun stubRecommendation(context: LayoutCompilerContext) {
        stubSearches(context, classic = recommendation(brandTokens), withProducts = recommendation(brandTokens))
    }

    private fun stubSearches(
        context: LayoutCompilerContext,
        classic: BrandsYouMayLikeRecommendationService.Recommendation?,
        withProducts: BrandsYouMayLikeRecommendationService.Recommendation?,
    ) {
        every {
            brandsYouMayLikeRecommendationService.resolveRecommendation(
                context = context,
                platformId = "web",
                includeProducts = false,
            )
        } returns classic
        every {
            brandsYouMayLikeRecommendationService.resolveRecommendation(
                context = context,
                platformId = "web",
                includeProducts = true,
            )
        } returns withProducts
    }

    private fun recommendation(tokens: List<Token<BRAND>>): BrandsYouMayLikeRecommendationService.Recommendation {
        return BrandsYouMayLikeRecommendationService.Recommendation(
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            brandTokens = tokens,
        )
    }

    private fun expectedUpdatedData(): BrandPageBrandsYouMayLikeUpdatedData {
        return BrandPageBrandsYouMayLikeUpdatedData(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
            assignsExperiment = true,
        )
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(session: SessionData): UnimplementedLayoutCompilerContext {
        val token = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = token
        }.apply { setRequestId("test-request") }
    }
}

private const val RECOMMENDER_CLASS_NAME = "BrandPageBrandsYouMayLikeSduiRecommender"
