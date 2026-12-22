package com.faire.search

import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.search.LayoutSDUISearchPageFetcher.FilterSectionsResponse
import com.faire.search.searcher.SelectedKeyCounter

internal object MissionRefinementMerger {
    /**
     * Unions refinements across mission queries, keeping the first query's copy of a shared section or pill.
     * Counts come from the first query with refinements. Returns null when no query has refinements.
     */
    fun merge(responses: List<SearchProductFilterSectionsRpcResponse>): FilterSectionsResponse? {
        val withRefinements = responses.filter { it.refinementContainer?.hasRefinements() == true }
        val baseResponse = withRefinements.firstOrNull() ?: return null
        val containers = withRefinements.mapNotNull { it.refinementContainer }

        val merged = containers.first().copy(
            refinementSections = containers.flatMap { it.refinementSections }.distinctBy { it.id ?: it.fieldName },
            filterSections = containers.flatMap { it.filterSections }.distinctBy { it.fieldName to it.displayName },
            refinementPills = containers.flatMap { it.refinementPills }.distinctBy { it.id ?: it.fieldName },
        )

        return FilterSectionsResponse(
            refinementContainer = merged,
            searchFilterPills = listOf(),
            formattedTotalProductsCount = baseResponse.formattedTotalProductsCount,
            totalProductsCount = baseResponse.totalProductsCount,
            selectedKeyCount = SelectedKeyCounter.countSelectedKeys(merged.refinementSections, merged.refinementPills),
        )
    }

    private fun RefinementContainer.hasRefinements(): Boolean {
        return refinementSections.isNotEmpty() || filterSections.isNotEmpty() || refinementPills.isNotEmpty()
    }
}
