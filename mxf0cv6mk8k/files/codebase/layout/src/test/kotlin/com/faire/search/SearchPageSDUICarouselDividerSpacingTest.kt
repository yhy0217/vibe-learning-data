package com.faire.search

import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.BOTTOM
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.IRRELEVANCE_CAROUSEL_COMPONENT_NAME
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.TOP
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUICarouselDividerSpacingTest {

    private val mockNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockEnv = mockk<Env>()
    private val mockSettings = mockk<Settings>(relaxed = true)
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockRetailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true)
    private val mockFindSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true)
    private val mockRenderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private lateinit var helper: SearchPageSDUIComponentHelpers

    @BeforeEach
    fun setUp() {
        every { mockRequestInformationProvider.getIfInScope() } returns null
        every { mockSessionDataProvider.get() } returns null
        every {
            mockRenderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                any(),
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708,
            )
        } returns null
        every {
            mockSettings.get(any<RetailerSessionData>(), ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925)
        } returns false

        mockkObject(ComponentContainerDefinitionConverter)
        every {
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(any())
        } returns null

        every { mockFindSimilarTilePostProcessor.applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }

        helper = SearchPageSDUIComponentHelpers(
            sduiNavigationLinkResolver = mockNavigationLinkResolver,
            stringTranslator = mockStringTranslator,
            requestInformationProvider = mockRequestInformationProvider,
            settings = mockSettings,
            sessionDataProvider = mockSessionDataProvider,
            headerCommunityComponentResolver = mockk(relaxed = true),
            findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            renderableTileAdaptorResolver = mockRenderableTileAdaptorResolver,
            productTileComponentsBuilder = ProductTileComponentsBuilder(
                sduiNavigationLinkResolver = mockNavigationLinkResolver,
                requestInformationProvider = mockRequestInformationProvider,
                env = mockEnv,
                sessionDataProvider = mockSessionDataProvider,
                retailerMilestoneDataLoader = mockRetailerMilestoneDataLoader,
                findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            ),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `treatment divider uses no content-adjacent padding so carousel L yields 24px`() {
        val topComponent = helper.buildCarouselHorizontalLineComponent(
            position = TOP,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
            viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            useTreatmentSpacing = true,
        )
        val bottomComponent = helper.buildCarouselHorizontalLineComponent(
            position = BOTTOM,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
            viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            useTreatmentSpacing = true,
        )

        assertThat(topComponent.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(topComponent.style?.responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(bottomComponent.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(bottomComponent.style?.responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
    }

    @Test
    fun `control divider keeps 16px content-adjacent padding`() {
        val topComponent = helper.buildCarouselHorizontalLineComponent(
            position = TOP,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )

        assertThat(topComponent.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(topComponent.style?.responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
    }
}
