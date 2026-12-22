package com.faire.search

import com.faire.common.UrlFactory
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.proto.data.Image
import com.faire.proto.data.RefinementKind.LATERAL
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SEARCH_GRID_END_REFINEMENT_CARDS
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.search.producers.SearchRefinementCardsProducer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUIComponentHelpersGridEndTest {
    private val mockStringTranslator = mockk<StringTranslator>(relaxed = true)
    private val mockUrlFactory = mockk<UrlFactory>()

    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val findSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true) {
        every { applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }
    }
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>(relaxed = true)

    private val helper = SearchPageSDUIComponentHelpers(
        sduiNavigationLinkResolver = navigationLinkResolver,
        stringTranslator = mockStringTranslator,
        requestInformationProvider = requestInformationProvider,
        settings = settings,
        sessionDataProvider = sessionDataProvider,
        headerCommunityComponentResolver = headerCommunityComponentResolver,
        findSimilarTilePostProcessor = findSimilarTilePostProcessor,
        renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver> {
            every { getRetailerSettingRenderableTileAdaptorOrNull(any(), any()) } returns null
        },
        productTileComponentsBuilder = ProductTileComponentsBuilder(
            sduiNavigationLinkResolver = navigationLinkResolver,
            requestInformationProvider = requestInformationProvider,
            env = mockk<Env>(relaxed = true),
            sessionDataProvider = sessionDataProvider,
            retailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true),
            findSimilarTilePostProcessor = findSimilarTilePostProcessor,
        ),
        sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ComponentContainerDefinitionConverter)
        every { ComponentContainerDefinitionConverter.getComponentContainerDefinition(any()) } returns null
        every { ComponentContainerDefinitionConverter.getProductComponentContainerData(any()) } returns null
        every { sessionDataProvider.get() } returns null
        every { requestInformationProvider.getIfInScope() } returns null
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `grid end carousel tiles navigate with spell check disabled and the grid end referrer type and log view and click events`() {
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns
            "https://faire.com/other".toHttpUrl()
        every {
            mockUrlFactory.searchPageUrl(any(), true, any(), any(), SEARCH_GRID_END_REFINEMENT_CARDS)
        } returns "https://faire.com/grid-end".toHttpUrl()
        val narrowingCard = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Candles",
            refinementQuery = "candles",
            image = Image(
                url = "https://cdn.faire.com/candles.jpg",
                token = "img_candles",
                width = 4000,
                height = 3000,
            ),
            kind = NARROWING,
        )
        val lateralCard = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Home Decor",
            refinementQuery = "home decor",
            image = Image(url = "https://cdn.faire.com/home-decor.jpg", token = "img_home_decor"),
            kind = LATERAL,
        )

        val component = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(narrowingCard, lateralCard),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = "candles",
            isFramedByDividers = true,
        )

        val tiles = component.carouselComponent!!.tiles
        assertThat(component.loggingData?.componentName).startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX)

        val expectedParametersByTile = listOf(
            listOf("request-id", "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel", "candles|0", "candles", "narrowing"),
            listOf("request-id", "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel", "home_decor|1", "home_decor", "lateral"),
        )
        assertThat(tiles).hasSize(expectedParametersByTile.size)
        tiles.zip(expectedParametersByTile).forEach { (tile, expectedParameters) ->
            assertThat(tile.onClick.single { it.navigate != null }.navigate?.link).isEqualTo("/grid-end")
            val image = tile.squareImageTile?.image
            assertThat(image?.width to image?.height).isEqualTo(250L to 250L)
            val viewEvent = tile.onView.single().logEvent!!
            val clickEvent = tile.onClick.single { it.logEvent != null }.logEvent!!
            assertThat(viewEvent.eventName).isEqualTo("search-grid_end_refinement_cards-action_category_impression")
            assertThat(viewEvent.parameters).containsExactlyElementsOf(expectedParameters)
            assertThat(clickEvent.eventName).isEqualTo("search-grid_end_refinement_cards-action_category_click")
            assertThat(clickEvent.parameters).containsExactlyElementsOf(expectedParameters)
        }
    }

    @Test
    fun `grid end carousel tiles use SquareImageTile with textLabel captions`() {
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns
            "https://faire.com/grid-end".toHttpUrl()
        val card = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Candles",
            refinementQuery = "candles",
            image = Image(
                url = "https://cdn.faire.com/candles.jpg",
                token = "img_candles",
                width = 4000,
                height = 3000,
            ),
            kind = NARROWING,
        )

        val tile = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(card),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = "candles",
            isFramedByDividers = true,
        ).carouselComponent!!.tiles.single()

        assertThat(tile.imageTile).isNull()
        assertThat(tile.squareImageTile?.label).isEqualTo("Candles")
        assertThat(tile.squareImageTile?.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.SQUARE)
        val image = tile.squareImageTile?.image
        assertThat(image?.width to image?.height).isEqualTo(250L to 250L)
        with(tile.squareImageTile!!.textLabel!!) {
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(slateTextSegments.single().content).isEqualTo("Candles")
            assertThat(slateTextSegments.single().type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(slateTextSegments.single().decorators).isEmpty()
        }
    }

    @Test
    fun `grid end titles use one copy for every refinement kind`() {
        every {
            mockStringTranslator.get("layout.server_driven_ui.search_grid_end_refinement_cards.title")
        } returns "Related to your search"

        val mobile = helper.buildGridEndRefinementCardsTitleComponentMobileOnly(
            requestId = "request-id",
            isGridImmersionEnabled = false,
        )
        val tabletAbove = helper.buildGridEndRefinementCardsTitleComponentTabletAbove(
            requestId = "request-id",
            isGridImmersionEnabled = false,
            isFramedByDividers = false,
        )

        assertThat(mobile.headerComponent?.title?.text).isEqualTo("Related to your search")
        assertThat(mobile.viewports).containsExactly(WebClientSize.MOBILE)
        assertThat(mobile.loggingData?.componentName).startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX)
        assertThat(tabletAbove.headerComponent?.title?.text).isEqualTo("Related to your search")
        assertThat(tabletAbove.viewports).containsExactlyInAnyOrder(
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        assertThat(tabletAbove.loggingData?.componentName).startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX)
    }

    @Test
    fun `grid end titles use header community component when enabled`() {
        enableHeaderCommunityComponent()
        every {
            mockStringTranslator.get("layout.server_driven_ui.search_grid_end_refinement_cards.title")
        } returns "Related to your search"

        val mobile = helper.buildGridEndRefinementCardsTitleComponentMobileOnly(
            requestId = "request-id",
            isGridImmersionEnabled = false,
        )
        val tabletAbove = helper.buildGridEndRefinementCardsTitleComponentTabletAbove(
            requestId = "request-id",
            isGridImmersionEnabled = false,
            isFramedByDividers = false,
        )

        assertThat(mobile.headerComponent).isNull()
        assertThat(mobile.viewports).containsExactly(WebClientSize.MOBILE)
        assertThat(mobile.loggingData!!.componentName).startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX)
        with(mobile.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Related to your search")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleSegment.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(textJustification).isEqualTo(TextJustification.START)
        }

        assertThat(tabletAbove.headerComponent).isNull()
        assertThat(tabletAbove.viewports).containsExactlyInAnyOrder(
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        assertThat(tabletAbove.loggingData!!.componentName).startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX)
        with(tabletAbove.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Related to your search")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleSegment.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
        }
    }

    @ParameterizedTest
    @CsvSource("false, XXL", "true, R")
    fun `grid end tablet above title top spacing depends on divider framing`(
        isFramedByDividers: Boolean,
        expectedTopSpacing: Spacing,
    ) {
        val tabletAbove = helper.buildGridEndRefinementCardsTitleComponentTabletAbove(
            requestId = "request-id",
            isGridImmersionEnabled = false,
            isFramedByDividers = isFramedByDividers,
        )

        assertThat(tabletAbove.style?.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = expectedTopSpacing))
    }

    @Test
    fun `grid end carousel spacing without dividers`() {
        val component = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = "candles",
            isFramedByDividers = false,
        )

        assertThat(component.style?.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XXS, tabletAndAbove = Spacing.R))
        assertThat(component.style?.responsiveBottomSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.XL))
    }

    @ParameterizedTest
    @CsvSource("top, SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP", "bottom, SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM")
    fun `grid end dividers are named for their template slot and render on every viewport`(
        position: String,
        expectedComponentName: String,
    ) {
        val component = helper.buildGridEndRefinementCardsDividerComponent(
            position = position,
            requestId = "request-id",
        )

        assertThat(component.dividerComponent).isNotNull()
        assertThat(component.loggingData?.componentName).isEqualTo(expectedComponentName)
        assertThat(component.viewports).isEmpty()
    }

    private fun enableHeaderCommunityComponent() {
        val retailerSession = mockk<RetailerSessionData>(relaxed = true)
        every { sessionDataProvider.get() } returns retailerSession
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSession) } returns true
    }
}
