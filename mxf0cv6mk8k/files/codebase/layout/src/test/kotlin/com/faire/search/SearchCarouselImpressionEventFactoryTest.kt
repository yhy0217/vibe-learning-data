package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.PageTemplates.Companion.fourColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplates
import com.faire.proto.data.CarouselComponent.LogImpressionEvent
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.SearchCarouselImpressionEventFactory.buildLogImpressionEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request-id"
private const val CONTAINER_NAME = "container"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "kq5u8hpqx3tc4fmjdgbn"
private const val CAROUSEL_TILE_COUNT = 5
private const val ROW_START_INDEX = 2

private val CAROUSEL_TILES_PER_SLIDE = ResponsiveFloat(
    mobileAndAbove = 2.1f,
    tabletAndAbove = 5.1f,
    desktopAndAbove = 6f,
    xLargeAndAbove = 8f,
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class SearchCarouselImpressionEventFactoryTest {
    @Test
    fun `resolves impression event from standard product grid`() {
        val impressionEvent = SearchCarouselImpressionEvent.resolve(
            template = ProductSearchPageTemplates().defaultPage,
            rowStartIndex = ROW_START_INDEX,
        )

        with(impressionEvent) {
            assertThat(rowStartIndex).isEqualTo(
                ResponsiveInt(
                    mobileAndAbove = ROW_START_INDEX,
                    tabletAndAbove = ROW_START_INDEX,
                    desktopAndAbove = ROW_START_INDEX,
                    xLargeAndAbove = ROW_START_INDEX,
                ),
            )
            assertThat(primaryGridViewPortWidth).isEqualTo(
                ResponsiveInt(
                    mobileAndAbove = 2,
                    tabletAndAbove = 4,
                    desktopAndAbove = 5,
                    xLargeAndAbove = 6,
                ),
            )
            assertThat(carouselAbsoluteStartIndex).isEqualTo(
                ResponsiveInt(
                    mobileAndAbove = 5,
                    tabletAndAbove = 9,
                    desktopAndAbove = 11,
                    xLargeAndAbove = 13,
                ),
            )
        }
    }

    @Test
    fun `primary grid position ignores non primary tile rows before the grid`() {
        val nonPrimaryRow = fourColumnRow.copy(
            components = List(4) {
                RowComponent(component = TileWrapperComponent, componentNamePrefix = "TOP_PICKS", isPrimary = false)
            },
        )
        val layoutRows = listOf(nonPrimaryRow) + List(3) { twoColumnRow }
        val template = PageTemplate(
            templateName = "TestTemplate",
            primaryPageComponentType = TileWrapperComponent,
            pageSize = 6,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = layoutRows,
                tabletAndAbove = layoutRows,
                desktopAndAbove = layoutRows,
                xLargeAndAbove = layoutRows,
            ),
        )

        val impressionEvent = SearchCarouselImpressionEvent.resolve(template = template, rowStartIndex = 1)

        with(impressionEvent) {
            assertThat(carouselAbsoluteStartIndex).isEqualTo(
                ResponsiveInt(mobileAndAbove = 3, tabletAndAbove = 3, desktopAndAbove = 3, xLargeAndAbove = 3),
            )
            assertThat(primaryGridViewPortWidth).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 2, desktopAndAbove = 2, xLargeAndAbove = 2),
            )
        }
    }

    @Test
    fun `caps carousel viewport width at tile count`() {
        assertThat(logImpressionEvent().carouselViewPortWidth).isEqualTo(
            ResponsiveInt(
                mobileAndAbove = 2,
                tabletAndAbove = 5,
                desktopAndAbove = 5,
                xLargeAndAbove = 5,
            ),
        )
    }

    @Test
    fun `copies postSlottingCandidateSetId without replacing request id`() {
        val logImpressionEvent = logImpressionEvent(postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID)

        assertThat(logImpressionEvent.parameters).containsExactly(REQUEST_ID, CONTAINER_NAME)
        assertThat(logImpressionEvent.postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    private fun logImpressionEvent(
        postSlottingCandidateSetId: String? = null,
    ): LogImpressionEvent = buildLogImpressionEvent(
        requestId = REQUEST_ID,
        containerName = CONTAINER_NAME,
        impressionEvent = SearchCarouselImpressionEvent.resolve(
            template = ProductSearchPageTemplates().defaultPage,
            rowStartIndex = ROW_START_INDEX,
        ),
        carouselTilesPerSlide = CAROUSEL_TILES_PER_SLIDE,
        carouselTileCount = CAROUSEL_TILE_COUNT,
        postSlottingCandidateSetId = postSlottingCandidateSetId,
    )
}
