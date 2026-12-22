package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.proto.data.FilterSection.FieldName.CART_SAVED_FOR_LATER
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SavedForLaterFilterSectionRenderer @Inject constructor() : ToggleFilterSectionRenderer(
    displayNameKey = "cart_filters.filter_section.saved_for_later",
    fieldName = CART_SAVED_FOR_LATER,
    filterKeyPrefix = CartFilters.SAVED_FOR_LATER_KEY_PREFIX,
)
