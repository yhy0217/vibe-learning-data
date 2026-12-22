package com.faire.carts.filter_sections.appliers

import com.faire.carts.filter_sections.FilterArguments

internal interface FilterApplier {
    fun updateFilterValues(filterKeys: Set<String>, filter: FilterArguments): FilterArguments
}
