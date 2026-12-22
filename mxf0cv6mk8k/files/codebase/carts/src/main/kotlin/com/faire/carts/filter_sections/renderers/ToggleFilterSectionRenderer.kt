package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterOption.SelectionState.FULLY_SELECTED
import com.faire.proto.data.FilterOption.SelectionState.UNSELECTED
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterSection.FieldFunction.FILTER
import com.faire.proto.data.FilterSection.SelectionType.TOGGLE
import com.faire.search.filters.FilterException

internal abstract class ToggleFilterSectionRenderer(
    private val displayNameKey: String,
    filterKeyPrefix: String,
    fieldName: FilterSection.FieldName,
) : FilterSectionRenderer(
    displayNameKey = displayNameKey,
    fieldFunction = FILTER,
    fieldName = fieldName,
    selectionType = TOGGLE,
    filterKeyPrefix = filterKeyPrefix,
    defaultPillTextKey = displayNameKey,
) {
    final override fun buildOptions(
        selectedFilterValues: Set<String>,
        resultCountsByFilterOptionValue: Map<String, Long>,
    ): List<FilterOption> {
        if (selectedFilterValues.size > 1) throw FilterException.tooManyKeys(filterKeyPrefix)

        val selectedFilterValue = selectedFilterValues.singleOrNull()

        val (availableFilterValue, resultsCount) = requireNotNull(resultCountsByFilterOptionValue.entries.singleOrNull()) {
            "Toggle filter for $filterKeyPrefix filter must have exactly one aggregation result"
        }

        val optionKey = CartFilters.buildOptionKey(filterKeyPrefix, availableFilterValue)

        val isSelected = selectedFilterValue == availableFilterValue

        return listOf(
            FilterOption(
                displayName = stringTranslator.get(displayNameKey),
                globalDisplayName = stringTranslator.get(displayNameKey),
                isSelected = isSelected,
                resultsCount = resultsCount,
                key = optionKey,
                selectionState = if (isSelected) FULLY_SELECTED else UNSELECTED,
            ),
        )
    }
}
