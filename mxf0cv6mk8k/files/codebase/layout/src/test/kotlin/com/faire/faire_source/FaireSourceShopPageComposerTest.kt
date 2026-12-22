package com.faire.faire_source

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MARKET_TITLE = "Market specials"
private const val MARKET_SUBTITLE = "vary by brand"

private val PADDED_HORIZONTAL_SPACING = ResponsiveSpacing(
    mobileAndAbove = Spacing.R,
    tabletAndAbove = Spacing.R,
    desktopAndAbove = Spacing.R,
)

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceShopPageComposerTest {

    private val mockPageTemplateSelector = mockk<PageTemplateSelector>(relaxed = true)
    private val mockSettings = mockk<Settings>()
    private val mockStringTranslator = mockk<StringTranslator>(relaxed = true)
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSessionData = mockk<RetailerSessionData>()

    private val mockEmptyPageTemplate = mockk<PageTemplate<*>>(relaxed = true)
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()
    private val mockNextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()

    private lateinit var pageComposer: FaireSourceShopPageComposer

    @BeforeEach
    fun setUp() {
        every { mockPageTemplateSelector.getEmptyTemplate(any()) } returns mockEmptyPageTemplate
        every { mockSessionDataProvider.get() } returns null
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns false

        every { mockNextOrActivePromotionalEventFetcher.getNextOrActive() } returns NullablePromotionalEvent(
            mockk<NullablePromotionalEvent.PromotionalEvent> {
                every { type } returns PromotionalEventType.FAIRE_MARKET_JANUARY_2026
                every { isShowtimeForRetailer } returns true
            },
        )
        every { mockStringTranslator.get("layout.faire_source.market_banner.title_specials") } returns MARKET_TITLE
        every { mockStringTranslator.get("layout.faire_source.market_banner.title_vary_by_brand") } returns MARKET_SUBTITLE

        pageComposer = buildPageComposer(isDualWriteEnabled = false)
    }

    @Test
    fun `market header sends the title sibling with the market icon as its prefix icon when dual-write is enabled on web`() {
        val header = buildPageComposer(isDualWriteEnabled = true)
            .getAboveFilterBarLayoutComponents(isMobileApp = false, requestId = "test-request-id")!!
            .components.single().headerComponent!!

        assertThat(header.title?.text).isEqualTo("<b>$MARKET_TITLE</b> $MARKET_SUBTITLE")
        assertThat(header.titleElementPrefixIcon?.icon).isEqualTo(header.title?.prefixElement?.icon)
        assertThat(header.titleElementPrefixIcon?.icon?.type).isEqualTo(FaireIcon.Type.FAIRE_SUMMER_MARKET)
        assertThat(header.titleElement?.slateTextSegments?.map { it.content to it.decorators }).containsExactly(
            MARKET_TITLE to listOf(TextDecorator.EMPHASIS),
            " $MARKET_SUBTITLE" to listOf(),
        )
    }

    @Test
    fun `market header sends the undecorated title sibling with the market icon as its prefix icon when dual-write is enabled on mobile`() {
        val header = buildPageComposer(isDualWriteEnabled = true)
            .getAboveFilterBarLayoutComponents(isMobileApp = true, requestId = "test-request-id")!!
            .components.single().headerComponent!!

        assertThat(header.title?.text).isEqualTo("$MARKET_TITLE $MARKET_SUBTITLE")
        assertThat(header.titleElementPrefixIcon?.icon).isEqualTo(header.title?.prefixElement?.icon)
        assertThat(header.titleElementPrefixIcon?.icon?.type).isEqualTo(FaireIcon.Type.FAIRE_SUMMER_MARKET)
        assertThat(header.titleElement?.slateTextSegments?.map { it.content to it.decorators }).containsExactly(
            MARKET_TITLE to listOf(),
            " $MARKET_SUBTITLE" to listOf(),
        )
    }

    @Test
    fun `market header sends only the legacy prefixed title when dual-write is disabled`() {
        val header = pageComposer
            .getAboveFilterBarLayoutComponents(isMobileApp = true, requestId = "test-request-id")!!
            .components.single().headerComponent!!

        assertThat(header.title?.text).isEqualTo("$MARKET_TITLE $MARKET_SUBTITLE")
        assertThat(header.title?.prefixElement?.icon?.type).isEqualTo(FaireIcon.Type.FAIRE_SUMMER_MARKET)
        assertThat(header.titleElement).isNull()
        assertThat(header.titleElementPrefixIcon).isNull()
    }

    @Test
    fun `getViewLayout runs the product view edge to edge when grid immersion is enabled`() {
        every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true

        val viewLayout = pageComposer.getViewLayout(
            sessionData = retailerSessionData,
            displayPageType = DisplayPageType.FAIRE_SOURCE_SHOP_PAGE,
        )

        assertThat(viewLayout.contentHorizontalPadding()).isEqualTo(
            ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
        )
    }

    @Test
    fun `getViewLayout pads the product view when grid immersion is disabled`() {
        every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false

        val viewLayout = pageComposer.getViewLayout(
            sessionData = retailerSessionData,
            displayPageType = DisplayPageType.FAIRE_SOURCE_SHOP_PAGE,
        )

        assertThat(viewLayout.contentHorizontalPadding()).isEqualTo(PADDED_HORIZONTAL_SPACING)
    }

    @Test
    fun `getViewLayout pads the brand view even when grid immersion is enabled`() {
        every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true

        val viewLayout = pageComposer.getViewLayout(
            sessionData = retailerSessionData,
            displayPageType = DisplayPageType.FAIRE_SOURCE_SHOP_BRAND_VIEW,
        )

        assertThat(viewLayout.contentHorizontalPadding()).isEqualTo(PADDED_HORIZONTAL_SPACING)
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows generic empty message when both filters and query are present`() {
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.title")
        } returns "No results found"
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.subtitle")
        } returns "Try a different search, check your spelling, or remove filters."

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf("category:home|decor"),
            query = "candles",
        )

        val component = result.components.single()
        assertHeaderComponent(
            component = component,
            expectedTitle = "No results found",
            expectedSubtitle = "Try a different search, check your spelling, or remove filters.",
        )
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows filter-specific message with clear filter CTA when only filters are present`() {
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title")
        } returns "No results found"
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.description")
        } returns "Try removing some filters to see more results."
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta")
        } returns "Clear all filters"

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf("category:home|decor"),
            query = null,
        )

        val component = result.components.single()
        assertHeaderComponent(
            component = component,
            expectedTitle = "No results found",
            expectedSubtitle = "Try removing some filters to see more results.",
            expectedSuffixCTA = "Clear all filters",
            expectedSuffixCTAOnClick = listOf(Action(clearFilter = ClearFilterAction())),
        )
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows community filter header when header community component is enabled`() {
        val retailerSessionData = mockk<RetailerSessionData>()
        every { mockSessionDataProvider.get() } returns retailerSessionData
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns true
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title")
        } returns "No results found"
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.description")
        } returns "Try removing some filters to see more results."
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta")
        } returns "Clear all filters"

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf("category:home|decor"),
            query = null,
        )

        val component = result.components.single()
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!) {
            assertThat(title!!.slateTextSegments.single().content).isEqualTo("No results found")
            assertThat(subtitle).isEqualTo("Try removing some filters to see more results.")
            assertThat(subtitleActionLabel).isEqualTo("Clear all filters")
            assertThat(subtitleActionOnClick).containsExactly(Action(clearFilter = ClearFilterAction()))
        }
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows query-specific message when only query is present`() {
        val query = "nonexistent product"
        every {
            mockStringTranslator.get(
                "layout.server_driven_ui.empty_filter_component_without_filters.title",
                query,
            )
        } returns "No results found for \"$query\""
        every {
            mockStringTranslator.get("layout.server_driven_ui.empty_filter_component_without_filters.sub_title")
        } returns "Try a different search or check your spelling."

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf(),
            query = query,
        )

        val component = result.components.single()
        assertHeaderComponent(
            component = component,
            expectedTitle = "No results found for \"nonexistent product\"",
            expectedSubtitle = "Try a different search or check your spelling.",
        )
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows generic empty message when no filters and no query`() {
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.title")
        } returns "No results found"
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.subtitle")
        } returns "Try a different search, check your spelling, or remove filters."

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf(),
            query = null,
        )

        val component = result.components.single()
        assertHeaderComponent(
            component = component,
            expectedTitle = "No results found",
            expectedSubtitle = "Try a different search, check your spelling, or remove filters.",
        )
    }

    @Test
    fun `buildEmptyResultsLayoutComponents shows generic empty message when no filters and empty query`() {
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.title")
        } returns "No results found"
        every {
            mockStringTranslator.get("layout.faire_source_shop.empty_result.subtitle")
        } returns "Try a different search, check your spelling, or remove filters."

        val result = pageComposer.buildEmptyResultsLayoutComponents(
            requestId = "test-request-id",
            pageNumber = 1,
            filterKeys = listOf(),
            query = "",
        )

        val component = result.components.single()
        assertHeaderComponent(
            component = component,
            expectedTitle = "No results found",
            expectedSubtitle = "Try a different search, check your spelling, or remove filters.",
        )
    }

    private fun assertHeaderComponent(
        component: Component,
        expectedTitle: String,
        expectedSubtitle: String,
        expectedSuffixCTA: String? = null,
        expectedSuffixCTAOnClick: List<Action> = listOf(),
    ) {
        assertThat(component.headerComponent).isNotNull()
        assertThat(component.headerComponent!!.title!!.text).isEqualTo(expectedTitle)
        assertThat(component.headerComponent!!.subTitle!!.text).isEqualTo(expectedSubtitle)
        assertThat(component.headerComponent!!.subTitle!!.suffixCTA).isEqualTo(expectedSuffixCTA)
        assertThat(component.headerComponent!!.subTitle!!.suffixCTAOnClick).isEqualTo(expectedSuffixCTAOnClick)
    }

    private fun buildPageComposer(isDualWriteEnabled: Boolean): FaireSourceShopPageComposer = FaireSourceShopPageComposer(
        integerFormatter = mockk(),
        nextOrActivePromotionalEventFetcher = mockNextOrActivePromotionalEventFetcher,
        pageTemplateSelector = mockPageTemplateSelector,
        settings = mockSettings,
        stringTranslator = mockStringTranslator,
        sessionDataProvider = mockSessionDataProvider,
        headerCommunityComponentResolver = headerCommunityComponentResolver,
        sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
    )

    private fun ViewLayout.contentHorizontalPadding(): ResponsiveSpacing? =
        content.single().style?.responsiveHorizontalPadding
}
