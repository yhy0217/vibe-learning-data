package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.CartFilters.FILTER_KEY_SEPARATOR
import com.faire.common.splitPair
import com.faire.localization.StringTranslator
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import jakarta.inject.Inject
import org.jetbrains.annotations.PropertyKey

internal abstract class FilterSectionRenderer(
    val filterKeyPrefix: String,
    @PropertyKey(resourceBundle = "strings") private val displayNameKey: String,
    @PropertyKey(resourceBundle = "strings") private val searchLabelKey: String? = null,
    private val fieldFunction: FilterSection.FieldFunction,
    private val fieldName: FilterSection.FieldName,
    private val selectionType: FilterSection.SelectionType,
    private val searchable: Boolean = false,
    private val defaultOptionKey: String? = null,
    private val defaultPillTextKey: String? = null,
) {
    @Inject
    protected lateinit var stringTranslator: StringTranslator

    fun buildFilterSection(
        filterKeys: Set<String>,
        aggregationResults: Map<String, Long>,
    ): FilterSection? {
        val applicableAggregationResults = aggregationResults
            .filterKeys { it.startsWith(filterKeyPrefix) }
            .mapKeys { it.key.splitPair(FILTER_KEY_SEPARATOR).second }

        val selectedFilterValues = CartFilters.getFilterValues(filterKeyPrefix, filterKeys)

        // If there are no applicable aggregation results or selected filter values, return null before doing work to build options
        if (applicableAggregationResults.none { it.value > 0L || it.key in selectedFilterValues }) return null

        val options = buildOptions(selectedFilterValues, applicableAggregationResults)

        // Sanity check that we have at least one option with a positive result count or that is selected,
        // in case buildOptions filtered out the only valid results.
        if (options.none { it.resultsCount!! > 0L || it.isSelected == true }) return null

        return FilterSection(
            displayName = stringTranslator.get(displayNameKey),
            shortDisplayName = stringTranslator.get(displayNameKey),
            fieldFunction = fieldFunction,
            fieldName = fieldName,
            formattedDisplayName = stringTranslator.get(displayNameKey),
            options = options,
            pillText = getPillText(options),
            searchable = searchable,
            searchLabelText = searchLabelKey?.let { stringTranslator.get(it) },
            selectionType = selectionType,
            defaultOptionKey = defaultOptionKey,
        )
    }

    protected abstract fun buildOptions(
        selectedFilterValues: Set<String>,
        resultCountsByFilterOptionValue: Map<String, Long>,
    ): List<FilterOption>

    private fun getPillText(options: List<FilterOption>): String {
        val selectedOptions = options.filter { it.isSelected!! }
        if (selectedOptions.isEmpty()) {
            return stringTranslator.get(defaultPillTextKey!!)
        }

        return selectedOptions.joinToString { it.displayName!! }
    }
}
