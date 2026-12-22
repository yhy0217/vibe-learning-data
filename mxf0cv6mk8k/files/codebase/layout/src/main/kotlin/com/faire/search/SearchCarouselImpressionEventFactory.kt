package com.faire.search

import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent.Type.TILE_WRAPPER
import com.faire.layout.page_template.countPrimaryPageComponentType
import com.faire.proto.data.CarouselComponent.LogImpressionEvent
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import kotlin.math.floor

private const val SEARCH_CAROUSEL_IMPRESSION_EVENT = "search-carousel-action_category_impression"

data class SearchCarouselImpressionEvent(
    val rowStartIndex: ResponsiveInt,
    val primaryGridViewPortWidth: ResponsiveInt,
    val carouselAbsoluteStartIndex: ResponsiveInt,
) {
    companion object {
        fun resolve(
            template: PageTemplate<*>,
            rowStartIndex: Int,
        ): SearchCarouselImpressionEvent {
            return SearchCarouselImpressionEventResolver.resolve(
                template = template,
                rowStartIndex = rowStartIndex,
            )
        }
    }

    private object SearchCarouselImpressionEventResolver {
        fun resolve(
            template: PageTemplate<*>,
            rowStartIndex: Int,
        ): SearchCarouselImpressionEvent {
            require(rowStartIndex >= 0)

            val mobileValues = resolveForRows(template.layoutTemplate.mobileRows(), rowStartIndex)
            val tabletValues = resolveForRows(template.layoutTemplate.tabletRows(), rowStartIndex)
            val desktopValues = resolveForRows(template.layoutTemplate.desktopRows(), rowStartIndex)
            val xLargeValues = resolveForRows(template.layoutTemplate.xLargeRows(), rowStartIndex)

            return SearchCarouselImpressionEvent(
                rowStartIndex = ResponsiveInt(
                    mobileAndAbove = rowStartIndex,
                    tabletAndAbove = rowStartIndex,
                    desktopAndAbove = rowStartIndex,
                    xLargeAndAbove = rowStartIndex,
                ),
                primaryGridViewPortWidth = ResponsiveInt(
                    mobileAndAbove = mobileValues.primaryGridWidth,
                    tabletAndAbove = tabletValues.primaryGridWidth,
                    desktopAndAbove = desktopValues.primaryGridWidth,
                    xLargeAndAbove = xLargeValues.primaryGridWidth,
                ),
                carouselAbsoluteStartIndex = ResponsiveInt(
                    mobileAndAbove = mobileValues.absoluteStartIndex,
                    tabletAndAbove = tabletValues.absoluteStartIndex,
                    desktopAndAbove = desktopValues.absoluteStartIndex,
                    xLargeAndAbove = xLargeValues.absoluteStartIndex,
                ),
            )
        }

        private fun resolveForRows(rows: List<RowTemplate>, rowStartIndex: Int): ViewportImpressionEventValues {
            val tileRows = rows.mapNotNull { row ->
                row.countPrimaryPageComponentType(TILE_WRAPPER).takeIf { it > 0 }
            }
            val primaryGridWidth = tileRows.getOrNull(rowStartIndex) ?: tileRows.lastOrNull() ?: 0
            val absoluteStartIndex = tileRows.take(rowStartIndex).sum() + 1
            return ViewportImpressionEventValues(
                primaryGridWidth = primaryGridWidth,
                absoluteStartIndex = absoluteStartIndex,
            )
        }

        private fun LayoutTemplate.mobileRows(): List<RowTemplate> = mobileAndAbove.orEmpty()

        private fun LayoutTemplate.tabletRows(): List<RowTemplate> = tabletAndAbove ?: mobileRows()

        private fun LayoutTemplate.desktopRows(): List<RowTemplate> = desktopAndAbove ?: tabletRows()

        private fun LayoutTemplate.xLargeRows(): List<RowTemplate> = xLargeAndAbove ?: desktopRows()

        private data class ViewportImpressionEventValues(
            val primaryGridWidth: Int,
            val absoluteStartIndex: Int,
        )
    }
}

/**
 * Builds the one-time impression event configuration for search result carousels.
 *
 * Clients MUST fire this event once on the same lifecycle as Component.onView. They
 * MUST resolve the backend-provided responsive values for the active viewport and emit PETE
 * parameters in this order: request id, container name, row start index, primary-grid viewport
 * width, carousel viewport width, carousel absolute start index, and postSlottingCandidateSetId.
 *
 * Carousel viewport width is the minimum of the floored tiles-per-slide and the number of tiles
 * in the carousel.
 *
 * [SearchCarouselImpressionEvent.carouselAbsoluteStartIndex] counts only primary-grid tile slots
 * before the carousel in the pre-injection page template. It MUST NOT include widths from earlier
 * carousels. Downstream position stitching independently adds every preceding carousel's visible
 * width to primary-grid positions; including those widths here would double-count them.
 */
internal object SearchCarouselImpressionEventFactory {
    fun buildLogImpressionEvent(
        requestId: String,
        containerName: String,
        impressionEvent: SearchCarouselImpressionEvent,
        carouselTilesPerSlide: ResponsiveFloat,
        carouselTileCount: Int,
        postSlottingCandidateSetId: String? = null,
    ): LogImpressionEvent = LogImpressionEvent(
        eventName = SEARCH_CAROUSEL_IMPRESSION_EVENT,
        parameters = listOf(requestId, containerName),
        rowStartIndex = impressionEvent.rowStartIndex,
        primaryGridViewPortWidth = impressionEvent.primaryGridViewPortWidth,
        carouselViewPortWidth = carouselTilesPerSlide.floorToResponsiveInt().cappedAt(carouselTileCount),
        carouselAbsoluteStartIndex = impressionEvent.carouselAbsoluteStartIndex,
        postSlottingCandidateSetId = postSlottingCandidateSetId,
    )

    private fun ResponsiveFloat.floorToResponsiveInt(): ResponsiveInt = ResponsiveInt(
        mobileAndAbove = mobileAndAbove?.floorToInt(),
        tabletAndAbove = tabletAndAbove?.floorToInt(),
        desktopAndAbove = desktopAndAbove?.floorToInt(),
        xLargeAndAbove = xLargeAndAbove?.floorToInt(),
    )

    private fun ResponsiveInt.cappedAt(tileCount: Int): ResponsiveInt = ResponsiveInt(
        mobileAndAbove = mobileAndAbove?.coerceAtMost(tileCount),
        tabletAndAbove = tabletAndAbove?.coerceAtMost(tileCount),
        desktopAndAbove = desktopAndAbove?.coerceAtMost(tileCount),
        xLargeAndAbove = xLargeAndAbove?.coerceAtMost(tileCount),
    )

    private fun Float.floorToInt(): Int = floor(toDouble()).toInt()
}
