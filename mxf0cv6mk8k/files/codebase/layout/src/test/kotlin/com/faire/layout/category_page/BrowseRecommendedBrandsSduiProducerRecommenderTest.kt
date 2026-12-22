package com.faire.layout.category_page

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.category.CategoryPathIdentifiers.HALLOWEEN_SHOP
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
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecommendedBrandsSduiProducerRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecommendedBrandsUpdatedData
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.recommendations.BrowseRecommendedBrandsRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.BrandTile
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.ResponsiveFloat
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseRecommendedBrandsSduiProducerRecommenderTest {
    private val browseRecommendedBrandsRecommendationService = mockk<BrowseRecommendedBrandsRecommendationService>()
    private val browseConfigFetcher = mockk<BrowseConfigFetcher>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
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

    private val recommender = BrowseRecommendedBrandsSduiProducerRecommender(
        browseRecommendedBrandsRecommendationService = browseRecommendedBrandsRecommendationService,
        brandCarouselBuilder = RecommenderBrandCarouselBuilderTestFactory.create(
            tileResolver = RecommenderBrandTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        browseConfigFetcher = browseConfigFetcher,
        layoutElementTranslator = layoutElementTranslator,
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        impressionsRecorder = impressionsRecorder,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandTokens = List(3) { Token.generate<BRAND>() }
    private val browseIdentifier = "browse_test_hub"
    private val mainTextTranslationString = "browse.recommended_brands.main_text"
    private val onClickEventName = "browse_recommended_brands_recommender_browse_test_hub_web"

    @Test
    fun `produces returns null when service returns no brand tokens`() {
        val context = compilerContext(session = retailerSession())
        every { browseRecommendedBrandsRecommendationService.resolveBrandTokens(context) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        every { browseRecommendedBrandsRecommendationService.resolveBrandTokens(context) } returns brandTokens
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = retailerToken,
                browseIdentifier = browseIdentifier,
                componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            )
        } returns ComponentConfiguration(onClickEventName = onClickEventName)

        val data = recommender.produces(context) as? BrowseRecommendedBrandsUpdatedData

        assertThat(data!!.onClickEventName).isEqualTo(onClickEventName)
        assertThat(data.recommenderClassName).isEqualTo("BrowseRecommendedBrandsSduiProducerRecommender")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
    }

    @Test
    fun `produces returns null on a seasonal hub`() {
        val context = compilerContext(session = retailerSession(), secondaryIdentifier = HALLOWEEN_SHOP)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = sampleData()
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = retailerToken,
                browseIdentifier = browseIdentifier,
                componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            )
        } returns null

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a brand carousel with the translated title`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        stubTranslatedMainText()

        val batch = enrichedBrandTilesBatch()
        every { batch.isEmpty() } returns false

        val component = recommender.convert(compilerContext(session = retailerSession()), sampleData(), batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Brands for Mother's Day")
        assertThat(component.loggingData?.componentName).isEqualTo(onClickEventName)
    }

    @Test
    fun `convert serves five tiles per slide with no xLarge override`() {
        val tilesPerSlide = convertAndGetTilesPerSlide()

        assertThat(tilesPerSlide?.desktopAndAbove).isEqualTo(5f)
        assertThat(tilesPerSlide?.xLargeAndAbove).isNull()
    }

    private fun convertAndGetTilesPerSlide(): ResponsiveFloat? {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        stubTranslatedMainText()

        val batch = enrichedBrandTilesBatch()
        every { batch.isEmpty() } returns false

        val context = compilerContext(session = retailerSession())
        val component = recommender.convert(context, sampleData(), batch).single()

        return component.carouselComponent?.style?.tileWidth?.fractional?.responsiveTilesPerSlide
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        stubTranslatedMainText()
        val batch = enrichedBrandTilesBatch()
        val context = compilerContext(session = retailerSession()).setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, sampleData(), batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BELOW_BREADCRUMB)
        assertThat(layoutElement.platform).isEqualTo(LayoutElement.Platform.WEB)
        assertThat(layoutElement.mainText).isEqualTo("Brands for Mother's Day")
        assertThat(layoutElement.mainTextColor).isEqualTo("#333333")
        assertThat(layoutElement.categoryPageIdentifier).isEqualTo(browseIdentifier)
        assertThat(layoutElement.retailerIdentifier).isEqualTo(retailerToken.id)
        assertThat(layoutElement.onClickEventName).isEqualTo(onClickEventName)
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrowseRecommendedBrandsSduiProducerRecommender")
        assertThat(layoutElement.tokens).containsExactlyElementsOf(brandTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.brandTile!!.token })
            .containsExactlyElementsOf(brandTokens.map { it.id })
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = retailerToken,
                browseIdentifier = browseIdentifier,
                componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            )
        } returns null

        val context = compilerContext(session = retailerSession()).setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, sampleData(), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(brandTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    private fun stubTranslatedMainText() {
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = retailerToken,
                browseIdentifier = browseIdentifier,
                componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            )
        } returns ComponentConfiguration(mainTextTranslationString = mainTextTranslationString)
        every { layoutElementTranslator.get(mainTextTranslationString) } returns "Brands for Mother's Day"
    }

    private fun enrichedBrandTilesBatch(): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.recoverBrandTiles(brandTokens) } returns brandTokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }
        return batch
    }

    private fun sampleData(): BrowseRecommendedBrandsUpdatedData = BrowseRecommendedBrandsUpdatedData(
        recommenderClassName = "BrowseRecommendedBrandsSduiProducerRecommender",
        onClickEventName = onClickEventName,
        recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
    )

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(
        session: SessionData,
        secondaryIdentifier: String = browseIdentifier,
    ): UnimplementedLayoutCompilerContext {
        val token = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = token
        }.apply {
            setSecondaryIdentifier(secondaryIdentifier)
            setPlatform(LayoutElement.Platform.WEB)
        }
    }
}
