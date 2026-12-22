package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.carouselBrandTokens
import com.faire.layout.carouselCopy
import com.faire.layout.recommendations.BrandsWithSimilarAttributesRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselStyle.LoopBehavior.DEFAULT_LOOP_BEHAVIOR
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageBrandsWithSimilarAttributesSduiRecommenderTest {
    private val brandsWithSimilarAttributesService = mockk<BrandsWithSimilarAttributesRecommendationService>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>()

    init {
        every { requestInformationProvider.getIfInScope() } returns null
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

    private val recommender = BrandPageBrandsWithSimilarAttributesSduiRecommender(
        brandsWithSimilarAttributesService = brandsWithSimilarAttributesService,
        brandCarouselBuilder = RecommenderBrandCarouselBuilderTestFactory.create(brandTileResolver),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        impressionsRecorder = impressionsRecorder,
        requestInformationProvider = requestInformationProvider,
        stringTranslator = stringTranslator,
    )

    private val brandToken = Token.generate<BRAND>()
    private val testRetailerToken = Token.generate<RETAILER>()
    private val carouselBrandTokens = List(5) { Token.generate<BRAND>() }

    @Test
    fun `update returns null when service returns no carousel`() {
        val context = compilerContext(session = retailerSession())
        every {
            brandsWithSimilarAttributesService.resolveCarousel(
                brandToken = brandToken,
                retailer = any(),
                requestId = any(),
                currentBrand = any(),
                platformId = "web",
            )
        } returns null

        assertThat(recommender.resolveUpdatedData(context)).isNull()
    }

    @Test
    fun `update returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        val carousel = BrandsWithSimilarAttributesRecommendationService.Carousel(
            mainText = "Brands with similar styles",
            onClickEventName = "web_brands_with_similar_styles_Aesthetic:Bohemian_carousel",
            brandTokens = carouselBrandTokens,
            componentContainerDefinition = null,
        )
        every {
            brandsWithSimilarAttributesService.resolveCarousel(
                brandToken = brandToken,
                retailer = any(),
                requestId = any(),
                currentBrand = any(),
                platformId = "web",
            )
        } returns carousel

        val data = recommender.resolveUpdatedData(context)!!

        assertThat(data.onClickEventName).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(carouselBrandTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = BrandPageBrandsWithSimilarAttributesUpdatedData(
            recommenderClassName = "BrandPageBrandsWithSimilarAttributesSduiRecommender",
            onClickEventName = "web_brands_with_similar_styles_Aesthetic:Bohemian_carousel",
            recoveryKeys = carouselBrandTokens.map { BrandForEnrichment(token = it) },
            type = null,
        )

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert renders a fully styled brand CarouselComponent on web`() {
        setUpUrlFactory()

        val component = convertCarousel(platform = LayoutElement.Platform.WEB)
        val carousel = component.carouselComponent!!

        assertCommonCarouselContent(component)
        assertThat(carousel.style?.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(carousel.style?.loopBehavior).isEqualTo(DEFAULT_LOOP_BEHAVIOR)
        assertThat(carousel.style?.tileSpacing).isNull()
        assertThat(carousel.style?.responsiveTileSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(carousel.style?.responsiveTileSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.backgroundColor).isNotEqualTo(ColorTokenKey.CORE_BACKGROUND_SECONDARY)

        val responsiveTilesPerSlide = carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!
        assertThat(responsiveTilesPerSlide.mobileAndAbove).isEqualTo(2f)
        assertThat(responsiveTilesPerSlide.tabletAndAbove).isEqualTo(4f)
        assertThat(responsiveTilesPerSlide.desktopAndAbove).isEqualTo(5f)
        assertThat(responsiveTilesPerSlide.xLargeAndAbove).isEqualTo(6f)
    }

    @Test
    fun `convert renders a fully styled brand CarouselComponent on mobile app`() {
        setUpUrlFactory()
        setUpMobileAppRequest()

        val component = convertCarousel(platform = LayoutElement.Platform.APP)
        val carousel = component.carouselComponent!!

        assertCommonCarouselContent(component)
        assertThat(carousel.style?.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(carousel.style?.loopBehavior).isEqualTo(DEFAULT_LOOP_BEHAVIOR)
        assertThat(carousel.style?.tileSpacing).isNull()
        assertThat(carousel.style?.responsiveTileSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(carousel.style?.responsiveTileSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(carousel.style?.tileWidth).isNull()
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        every { stringTranslator.get(BrandPageBrandsWithSimilarAttributesSduiRecommender.CAROUSEL_TITLE_STRING_KEY) } returns
            "Brands with similar styles"
        val componentContainerDefinition = ComponentContainerDefinition()
        val batch = batchWithBrandTiles()
        val data = carouselData().copy(componentContainerDefinition = componentContainerDefinition)
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.mainText).isEqualTo("Brands with similar styles")
        assertThat(layoutElement.onClickEventName).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrandPageBrandsWithSimilarAttributesSduiRecommender")
        assertThat(layoutElement.loggingData?.componentContainerDefinition).isEqualTo(componentContainerDefinition)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(carouselBrandTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.brandTile!!.token })
            .containsExactlyElementsOf(carouselBrandTokens.map { it.id })
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val data = carouselData()
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(carouselBrandTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips recommendation retrieval when the second carousel is not on the feed page`() {
        val context = feedContext(pageNumber = 1)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = 5_000L))).isNull()
    }

    @Test
    fun `produces retrieves recommendations on the control compiler regardless of feed placement`() {
        val context = compilerContext(session = retailerSession())
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageLayoutCompiler>())
            .setPageNumber(1)
            .setPageSize(60)
        stubCarousel()

        assertThat(recommender.produces(context, BrandPageCarouselGate.TemplateOnly)).isEqualTo(expectedUpdatedData())
    }

    @ParameterizedTest
    @ValueSource(ints = [2, 3])
    @Requirement("BPIS-32")
    fun `produces evaluates the second carousel on every insertion page for compaction`(pageNumber: Int) {
        val context = feedContext(pageNumber = pageNumber)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = 5_000L))).isEqualTo(expectedUpdatedData())
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, 18L])
    @Requirement("BPIS-32")
    fun `produces retrieves recommendations on page 1 when a small or empty catalog stacks the slot there`(
        catalogTotal: Long,
    ) {
        val context = feedContext(pageNumber = 1)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = catalogTotal)))
            .isEqualTo(expectedUpdatedData())
    }

    private fun feedContext(pageNumber: Int): LayoutCompilerContext {
        return compilerContext(session = retailerSession())
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageFeedLayoutCompiler>())
            .setPageNumber(pageNumber)
            .setPageSize(60)
    }

    private inline fun <reified T : LayoutCompiler<*>> compilerIncludingRecommender(): T = mockk(relaxed = true) {
        every { getPageTemplate(any()) } returns mockk {
            every { orderedRecommenderClassNames(any()) } returns listOf(RECOMMENDER_CLASS_NAME)
        }
    }

    private fun stubCarousel() {
        every {
            brandsWithSimilarAttributesService.resolveCarousel(
                brandToken = brandToken,
                retailer = any(),
                requestId = any(),
                currentBrand = any(),
                platformId = "web",
            )
        } returns BrandsWithSimilarAttributesRecommendationService.Carousel(
            mainText = "Brands with similar styles",
            onClickEventName = "web_brands_with_similar_styles_Aesthetic:Bohemian_carousel",
            brandTokens = carouselBrandTokens,
            componentContainerDefinition = null,
        )
    }

    private fun expectedUpdatedData(): BrandPageBrandsWithSimilarAttributesUpdatedData {
        return BrandPageBrandsWithSimilarAttributesUpdatedData(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            onClickEventName = "web_brands_with_similar_styles_Aesthetic:Bohemian_carousel",
            recoveryKeys = carouselBrandTokens.map { BrandForEnrichment(token = it) },
            type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
        )
    }

    private fun convertCarousel(platform: LayoutElement.Platform): Component =
        recommender.convert(
            context = compilerContext(session = retailerSession(), platform = platform),
            data = carouselData(),
            batch = batchWithBrandTiles(),
        ).single()

    private fun carouselData(): BrandPageBrandsWithSimilarAttributesUpdatedData = BrandPageBrandsWithSimilarAttributesUpdatedData(
        recommenderClassName = "BrandPageBrandsWithSimilarAttributesSduiRecommender",
        onClickEventName = "web_brands_with_similar_styles_Aesthetic:Bohemian_carousel",
        recoveryKeys = carouselBrandTokens.map { BrandForEnrichment(token = it) },
        type = null,
    )

    private fun batchWithBrandTiles(): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverBrandTiles(carouselBrandTokens) } returns carouselBrandTokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }
        return batch
    }

    private fun assertCommonCarouselContent(component: Component) {
        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselBrandTokens()).containsExactlyElementsOf(carouselBrandTokens.map { it.id })
        assertThat(component.carouselCopy()["title"]).isEqualTo("Brands with similar styles")
        assertThat(component.loggingData?.componentName)
            .isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
        assertThat(component.carouselComponent!!.tiles).hasSize(carouselBrandTokens.size)
    }

    private fun setUpUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        every { stringTranslator.get(BrandPageBrandsWithSimilarAttributesSduiRecommender.CAROUSEL_TITLE_STRING_KEY) } returns
            "Brands with similar styles"
    }

    private fun setUpMobileAppRequest() {
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.isMobileApp } returns true
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        return session
    }

    private fun compilerContext(
        session: SessionData,
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = testRetailerToken
            override val retailer: LayoutRetailer? = LayoutRetailer(
                token = testRetailerToken.id,
                countryCode = "USA",
            )
        }.apply {
            setBrand(LayoutBrand(token = brandToken.id))
            setDisplayPage(LayoutElement.DisplayPage.BRAND_PAGE)
            setIdentifier(brandToken.id)
            setPlatform(platform)
            setRequestId("test-request")
        }
    }
}

private const val RECOMMENDER_CLASS_NAME = "BrandPageBrandsWithSimilarAttributesSduiRecommender"
