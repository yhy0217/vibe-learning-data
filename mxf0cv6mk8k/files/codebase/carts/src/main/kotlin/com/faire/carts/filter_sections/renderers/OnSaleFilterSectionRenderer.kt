package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.proto.data.FilterSection.FieldName.CART_ON_SALE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnSaleFilterSectionRenderer @Inject constructor() : ToggleFilterSectionRenderer(
    displayNameKey = "cart_filters.filter_section.on_sale",
    fieldName = CART_ON_SALE,
    filterKeyPrefix = CartFilters.SALE_PREFIX,
)
