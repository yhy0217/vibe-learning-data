package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.SDUISectionFactory
import com.faire.layout.brand_page.BrandPageGridFilteredComponentsComposer.compose
import com.faire.layout.brand_page.BrandPageGridFilteredComponentsComposer.composeFeed
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Spacing
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.filters.SearchFilterKeys
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "req-composer"
private val PAGINATION = PaginationData(
    pageNumber = 1L,
    pageSize = 60L,
    pageCount = 1L,
    totalResults = 6L,
)
private val NO_RESULTS_PAGINATION = PaginationData(
    pageNumber = 1L,
    pageSize = 60L,
    pageCount = 0L,
    totalResults = 0L,
)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridFilteredComponentsComposerTest {
    private val pageTemplates = BrandPageGridPageTemplates()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    @Test
    fun `assigns template widths for mobile tablet desktop and x-large`() {
        val components = tileComponents(count = 6)

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = components,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = components.map { it.loggingData!!.componentInstanceIdentifier!! },
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.layoutComponents!!.components).isEqualTo(components)
        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove).hasSize(6)
            assertThat(mobileAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_HALF.width)
            assertThat(tabletAndAbove).hasSize(6)
            assertThat(tabletAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_FIFTH.width)
            assertThat(desktopAndAbove).hasSize(6)
            assertThat(desktopAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_FIFTH.width)
            assertThat(xLargeAndAbove).hasSize(6)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_SIXTH.width)
        }
    }

    @Test
    fun `assigns the same template widths for the nav ux treatment as for control`() {
        val treatmentPageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = true)
        val components = tileComponents(count = 6)

        val response = compose(
            pageTemplates = treatmentPageTemplates,
            pageNumber = 1L,
            tileComponents = components,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = components.map { it.loggingData!!.componentInstanceIdentifier!! },
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_HALF.width)
            assertThat(tabletAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_FIFTH.width)
            assertThat(desktopAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_FIFTH.width)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_SIXTH.width)
        }
    }

    @Test
    fun `uses the product listing grid tile spacing`() {
        val components = tileComponents(count = 2)

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = components,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1", "p_2"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
        with(response.layoutComponents!!.layout!!.flowLayout!!) {
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
        }
    }

    @Test
    fun `passes through pagination requestId and productTokens`() {
        val productTokens = listOf("p_a", "p_b")
        val expectedPagination = PaginationData(
            pageNumber = 2L,
            pageSize = 24L,
            pageCount = 3L,
            totalResults = 50L,
        )

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 2L,
            tileComponents = tileComponents(count = 2),
            paginationData = expectedPagination,
            requestId = "req-passthrough",
            filterKeys = listOf(),
            productTokens = productTokens,
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        with(response) {
            assertThat(paginationData!!.pageNumber).isEqualTo(2L)
            assertThat(paginationData!!.pageSize).isEqualTo(24L)
            assertThat(paginationData!!.pageCount).isEqualTo(3L)
            assertThat(paginationData!!.totalResults).isEqualTo(50L)
            assertThat(requestId).isEqualTo("req-passthrough")
            assertThat(this.productTokens).containsExactly("p_a", "p_b")
        }
    }

    @Test
    fun `showFilters is true when there are results`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tileComponents(count = 1),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isTrue()
    }

    @Test
    @Requirement("BPIS-23")
    fun `product feed does not include an unlisted-product call to action`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tileComponents(count = 2),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1", "p_2"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.layoutComponents!!.components.mapNotNull { it.loggingData?.componentName })
            .noneMatch { it.contains("UNLISTED", ignoreCase = true) }
        assertThat(response.layoutComponents!!.components).allMatch { component ->
            component.tileWrapperComponent != null && component.buttonComponent == null
        }
    }

    @Test
    fun `showFilters is false for control featured tab with results`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tileComponents(count = 1),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            productTokens = listOf("p_1"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isFalse()
    }

    @Test
    fun `showFilters is true for treatment featured tab with results`() {
        val response = compose(
            pageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = true),
            pageNumber = 1L,
            tileComponents = tileComponents(count = 1),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            productTokens = listOf("p_1"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `showFilters is true on an empty page when the overall result set is non-empty`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 2L,
            tileComponents = listOf(),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isTrue()
        assertThat(response.layoutComponents!!.components).isEmpty()
    }

    @Test
    fun `no-results header is shown with filter messaging when empty and filtered`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title")
        } returns "No results match these filters"
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.description")
        } returns "Adjust or clear your filters to see more results."
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta")
        } returns "Clear filters"

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf("color:red"),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.style!!.horizontalSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results match these filters")
        assertThat(component.headerComponent!!.subTitle!!.text).isEqualTo("Adjust or clear your filters to see more results.")
        assertThat(component.headerComponent!!.subTitle!!.suffixCTA).isEqualTo("Clear filters")
        assertThat(component.headerComponent!!.subTitle!!.suffixCTAOnClick).containsExactly(
            Action(clearFilter = ClearFilterAction()),
            Action(
                logEvent = LoggingAction(
                    eventName = "retailers-filter_clear-click",
                    parameters = listOf("Brand Page", "no_results_clear_all", ""),
                ),
            ),
        )
        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `community no-results header is shown with filter messaging when empty and filtered`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title")
        } returns "No results match these filters"
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.description")
        } returns "Adjust or clear your filters to see more results."
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta")
        } returns "Clear filters"

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf("color:red"),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = true,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!) {
            assertThat(title!!.slateTextSegments.single().content).isEqualTo("No results match these filters")
            assertThat(subtitle).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(subtitleActionLabel).isEqualTo("Clear filters")
            assertThat(subtitleActionOnClick).containsExactly(
                Action(clearFilter = ClearFilterAction()),
                Action(
                    logEvent = LoggingAction(
                        eventName = "retailers-filter_clear-click",
                        parameters = listOf("Brand Page", "no_results_clear_all", ""),
                    ),
                ),
            )
        }
        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `no-results header is shown with query messaging when empty with a query and no filters`() {
        every {
            stringTranslator.get(
                "layout.server_driven_ui.empty_filter_component_without_filters.title",
                "candles",
            )
        } returns "No results match \"candles\""
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_without_filters.sub_title")
        } returns "Try searching other keywords."

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = "candles",
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results match \"candles\"")
        assertThat(component.headerComponent!!.subTitle!!.text).isEqualTo("Try searching other keywords.")
        assertThat(response.showFilters).isFalse()
    }

    @Test
    fun `no-results header is shown with generic messaging when empty with no query or filters`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component.title")
        } returns "No results available"

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results available")
        assertThat(component.headerComponent!!.subTitle!!.text).isEqualTo("")
        assertThat(response.showFilters).isFalse()
    }

    @Test
    fun `showFilters is false when empty and unfiltered`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isFalse()
    }

    @Test
    fun `no-results header uses generic messaging for control featured tab with zero results`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component.title")
        } returns "No results available"

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results available")
        assertThat(component.headerComponent!!.subTitle!!.text).isEqualTo("")
        assertThat(component.headerComponent!!.subTitle!!.suffixCTA).isNull()
        assertThat(response.showFilters).isFalse()
    }

    @Test
    fun `showFilters is true for treatment featured tab with zero results`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component.title")
        } returns "No results available"

        val response = compose(
            pageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = true),
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results available")
        assertThat(component.headerComponent!!.subTitle!!.suffixCTA).isNull()
        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `no-results header uses filter messaging for treatment featured tab with extra filters`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title")
        } returns "No results match these filters"
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.description")
        } returns "Adjust or clear your filters to see more results."
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta")
        } returns "Clear filters"

        val response = compose(
            pageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = true),
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY, "color:red"),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = response.layoutComponents!!.components.single()
        assertThat(component.headerComponent!!.title!!.text).isEqualTo("No results match these filters")
        assertThat(component.headerComponent!!.subTitle!!.suffixCTA).isEqualTo("Clear filters")
        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `showFilters is true when empty but filtered`() {
        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = listOf(),
            paginationData = NO_RESULTS_PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf("color:red"),
            productTokens = listOf(),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `passes through retrieval debug info queries`() {
        val debugQueries = listOf(RetrievalQuery(namedQuery = "test_query"))

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tileComponents(count = 1),
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1"),
            retrievalDebugInfoQueries = debugQueries,
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.retrievalDebugInfoQueries).isEqualTo(debugQueries)
    }

    @Test
    fun `prepends results header as first full-width component when provided`() {
        val tiles = tileComponents(count = 2)
        val resultsHeader = resultsHeaderComponent()

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tiles,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1", "p_2"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            resultsHeader = resultsHeader,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        with(response.layoutComponents!!) {
            assertThat(components).hasSize(3)
            assertThat(components[0]).isEqualTo(resultsHeader)
            assertThat(components.drop(1)).isEqualTo(tiles)
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            listOf(mobileAndAbove, tabletAndAbove, desktopAndAbove, xLargeAndAbove).forEach { viewport ->
                assertThat(viewport.first().componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)
                assertThat(viewport.first().componentIndex).isEqualTo(0)
                assertThat(viewport.drop(1).map { it.componentIndex }).containsExactly(1, 2)
            }
        }
    }

    @Test
    fun `does not prepend layout config when results header is absent`() {
        val tiles = tileComponents(count = 2)

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tiles,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1", "p_2"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            resultsHeader = null,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.layoutComponents!!.components).isEqualTo(tiles)
        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactly(0, 1)
        }
    }

    @Test
    fun `omits nav carousel when results header is present`() {
        val tiles = tileComponents(count = 2)
        val resultsHeader = resultsHeaderComponent()
        val navCarousel = Component(carouselComponent = CarouselComponent())

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = tiles,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = listOf("p_1", "p_2"),
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = "candles",
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            resultsHeader = resultsHeader,
            navCarousel = navCarousel,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        with(response.layoutComponents!!) {
            assertThat(components).hasSize(3)
            assertThat(components[0]).isEqualTo(resultsHeader)
            assertThat(components.drop(1)).isEqualTo(tiles)
            assertThat(components).allMatch { it.carouselComponent == null }
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            listOf(mobileAndAbove, tabletAndAbove, desktopAndAbove, xLargeAndAbove).forEach { viewport ->
                assertThat(viewport.first().componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)
                assertThat(viewport.first().componentIndex).isEqualTo(0)
                assertThat(viewport.drop(1).map { it.componentIndex }).containsExactly(1, 2)
            }
        }
    }

    @Test
    fun `prepends full-width nav carousel layout config without changing productTokens`() {
        val components = tileComponents(count = 2)
        val navCarousel = Component(carouselComponent = CarouselComponent())
        val productTokens = listOf("p_1", "p_2")

        val response = compose(
            pageTemplates = pageTemplates,
            pageNumber = 1L,
            tileComponents = components,
            paginationData = PAGINATION,
            requestId = REQUEST_ID,
            filterKeys = listOf(),
            productTokens = productTokens,
            retrievalDebugInfoQueries = listOf(),
            isGridImmersionEnabled = false,
            query = null,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = false,
            navCarousel = navCarousel,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        assertThat(response.productTokens).containsExactlyElementsOf(productTokens)
        val layoutComponents = response.layoutComponents!!
        assertThat(layoutComponents.components).hasSize(3)
        assertThat(layoutComponents.components.take(2)).isEqualTo(components)
        assertThat(layoutComponents.components.last().carouselComponent).isNotNull()

        val configs = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
            .forEach { viewport ->
                assertThat(viewport.first().componentWidth).isEqualTo(100f)
                assertThat(viewport.first().componentIndex).isEqualTo(2)
            }
    }

    private fun resultsHeaderComponent(): Component {
        return Component(
            headerComponent = HeaderComponent(),
            loggingData = ComponentLoggingData(componentName = "brand_page_results_header"),
        )
    }

    @Test
    @Requirement("BPIS-28")
    fun `feed zero results keeps compiled carousels full width under the no-results header`() {
        val carousels = feedCarousels(count = 2)

        val response = composedFeed(
            feedLayoutComponents = feedLayout(components = carousels, widths = listOf(50f, 50f)),
            paginationData = NO_RESULTS_PAGINATION,
            filterKeys = listOf("color:Red"),
        )

        val components = response.layoutComponents!!.components
        with(components) {
            assertThat(this).hasSize(3)
            assertThat(first().headerComponent).isNotNull()
            assertThat(drop(1)).isEqualTo(carousels)
        }
        assertTrailingFullWidthOnAllViewports(
            configs = response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!,
            trailingIndices = 1..2,
        )
    }

    @Test
    @Requirement("BPIS-28")
    fun `feed zero results lays out the no-results header before the carousels on every viewport`() {
        val carousels = feedCarousels(count = 2)

        val response = composedFeed(
            feedLayoutComponents = feedLayout(components = carousels, widths = listOf(100f, 100f)),
            paginationData = NO_RESULTS_PAGINATION,
            query = "candles",
        )

        val layoutComponents = response.layoutComponents!!
        assertThat(layoutComponents.components.first().headerComponent).isNotNull()
        val configs = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
            .forEach { viewport ->
                assertThat(viewport.map { it.componentIndex }).containsExactly(0, 1, 2)
            }
    }

    @Test
    @Requirement("BPIS-28")
    fun `feed zero results keeps the collapsed stacked divider order from the compiled layout`() {
        val divider = Component(dividerComponent = DividerComponent())
        val carousels = feedCarousels(count = 2)
        val components = listOf(divider, carousels[0], divider, divider, carousels[1], divider)
        val collapsed = BrandPageFeedCarouselSlotStyle.collapseStackedDividers(
            feedLayout(components = components, widths = components.map { 100f }),
        )!!

        val response = composedFeed(feedLayoutComponents = collapsed, paginationData = NO_RESULTS_PAGINATION)

        val configs = response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
            .forEach { viewport ->
                assertThat(viewport.map { it.componentIndex }).containsExactly(0, 1, 2, 3, 5, 6)
            }
    }

    @Test
    @Requirement("BPIS-3")
    fun `feed results return the compiled layout unchanged`() {
        val tiles = tileComponents(count = 2)
        val feedLayout = feedLayout(components = tiles + navCarousel(), widths = listOf(50f, 50f, 100f))

        val response = composedFeed(
            feedLayoutComponents = feedLayout,
            paginationData = PAGINATION,
            productTokens = tiles.map { it.loggingData!!.componentInstanceIdentifier!! },
        )

        assertThat(response.layoutComponents).isEqualTo(feedLayout)
    }

    @Test
    @Requirement("BPIS-3")
    fun `feed zero results keep the compiled nav carousel last under the no-results header`() {
        val carousels = feedCarousels(count = 2)
        val navCarousel = navCarousel()

        val response = composedFeed(
            feedLayoutComponents = feedLayout(components = carousels + navCarousel, widths = listOf(50f, 50f, 50f)),
            paginationData = NO_RESULTS_PAGINATION,
        )

        val components = response.layoutComponents!!.components
        with(components) {
            assertThat(first().headerComponent).isNotNull()
            assertThat(drop(1)).isEqualTo(carousels + navCarousel)
        }
        assertTrailingFullWidthOnAllViewports(
            configs = response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!,
            trailingIndices = 1..3,
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `feed zero results keep the compiled feed spacing`() {
        val spacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.R)
        val feedLayout = feedLayout(components = feedCarousels(count = 1), widths = listOf(100f)).let {
            it.copy(
                layout = SDUISectionFactory.createFlowLayout(
                    responsiveComponentLayoutConfigs = it.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!,
                    rowSpacing = spacing,
                    columnSpacing = spacing,
                ),
            )
        }

        val response = composedFeed(
            feedLayoutComponents = feedLayout,
            paginationData = NO_RESULTS_PAGINATION,
        )

        val flowLayout = response.layoutComponents!!.layout!!.flowLayout!!
        with(flowLayout) {
            assertThat(rowSpacing).isEqualTo(spacing)
            assertThat(columnSpacing).isEqualTo(spacing)
        }
    }

    private fun assertTrailingFullWidthOnAllViewports(
        configs: ResponsiveComponentLayoutConfigs,
        trailingIndices: IntRange,
    ) {
        val expected = listOf(0 to ComponentWidths.FULL_WIDTH.width) +
            trailingIndices.map { it to ComponentWidths.FULL_WIDTH.width }
        with(configs) {
            listOf(mobileAndAbove, tabletAndAbove, desktopAndAbove, xLargeAndAbove).forEach { viewport ->
                assertThat(
                    viewport.map { it.componentIndex to it.componentWidth },
                ).containsExactlyElementsOf(expected)
            }
        }
    }

    private fun composedFeed(
        feedLayoutComponents: LayoutComponents,
        paginationData: PaginationData,
        productTokens: List<String> = listOf(),
        filterKeys: List<String> = listOf(),
        query: String? = null,
    ): GetBrandPageSDUIFilteredComponentsResponse = composeFeed(
        feedLayoutComponents = feedLayoutComponents,
        pageTemplates = pageTemplates,
        pageNumber = 1L,
        paginationData = paginationData,
        requestId = REQUEST_ID,
        filterKeys = filterKeys,
        productTokens = productTokens,
        retrievalDebugInfoQueries = listOf(),
        query = query,
        stringTranslator = stringTranslator,
        useHeaderCommunityComponent = false,
        isGridImmersionEnabled = false,
        sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
    )

    private fun navCarousel(): Component = Component(
        carouselComponent = CarouselComponent(),
        loggingData = ComponentLoggingData(componentName = "nav"),
    )

    private fun feedCarousels(count: Int): List<Component> {
        return (1..count).map { index ->
            Component(
                carouselComponent = CarouselComponent(),
                loggingData = ComponentLoggingData(componentName = "feed_carousel_$index"),
            )
        }
    }

    private fun feedLayout(components: List<Component>, widths: List<Float>): LayoutComponents {
        val configs = widths.mapIndexed { index, width ->
            ResponsiveComponentLayoutConfig(componentWidth = width, componentIndex = index)
        }
        return LayoutComponents(
            components = components,
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                    mobileAndAbove = configs,
                    tabletAndAbove = configs,
                    desktopAndAbove = configs,
                    xLargeAndAbove = configs,
                ),
            ),
        )
    }

    private fun tileComponents(count: Int): List<Component> {
        return (1..count).map { index ->
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentInstanceIdentifier = "p_$index"),
            )
        }
    }
}
