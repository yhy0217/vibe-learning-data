package com.faire.layout_compiler

import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Section
import com.faire.proto.data.ViewLayout

/**
 * Converts a compiled [ViewLayout] into the FPS batch response served by filtered-components
 * endpoints. The flow (grid) section becomes [GetSDUIFilteredComponentsResponse.layoutComponents]
 * and the remaining section (at most one) becomes
 * [GetSDUIFilteredComponentsResponse.aboveFilterBarLayoutComponents]; section styling is
 * intentionally dropped because FPS styling lives on the page shell's placeholder section.
 *
 * Impressions are not recorded here: the compile that produced the [ViewLayout] records them
 * through the regular pipeline, with
 * [com.faire.layout_compiler.events.LayoutImpressionsRecorder.ImpressionPagination] applying the
 * feed-absolute tile positions.
 */
internal object FilteredComponentsResponseConverter {
    fun convert(
        viewLayout: ViewLayout,
        pageNumber: Int,
        pageSize: Int,
        totalResults: Int,
        retrievalDebugInfoQueries: List<RetrievalQuery> = listOf(),
    ): GetSDUIFilteredComponentsResponse {
        val (flowSections, otherSections) = viewLayout.content
            .partition { it.layoutSection?.layout?.flowLayout != null }
        require(flowSections.size <= 1) {
            "FPS conversion supports at most one flow (grid) section, got ${flowSections.size}"
        }
        require(otherSections.size <= 1) {
            "FPS conversion supports at most one rendered section beside the flow (grid) section, " +
                "got ${otherSections.size}"
        }

        return GetSDUIFilteredComponentsResponse(
            aboveFilterBarLayoutComponents = toLayoutComponents(otherSections.singleOrNull()),
            layoutComponents = flowSections.singleOrNull()?.layoutSection?.let {
                LayoutComponents(components = it.components, layout = it.layout)
            },
            paginationData = PaginationData(
                pageNumber = pageNumber.toLong(),
                pageSize = pageSize.toLong(),
                pageCount = (totalResults / pageSize).toLong(),
                totalResults = totalResults.toLong(),
            ),
            retrievalDebugInfoQueries = retrievalDebugInfoQueries,
        )
    }

    private fun toLayoutComponents(section: Section?): LayoutComponents? {
        val components = section?.layoutSection?.components ?: section?.columnSection?.components ?: listOf()
        if (components.isEmpty()) return null
        return LayoutComponents(
            components = components,
            layout = section?.layoutSection?.layout,
        )
    }
}
