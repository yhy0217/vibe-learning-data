package com.faire.pdp.producers.suggested_orders

import com.faire.proto.data.ProductOption

/**
 * Names a listing by its own variation values for the suggested-order row title, e.g. `"Blue,
 * Large"`, rather than the catalog's own display name, which joins the same values with `" / "`.
 */
internal object SuggestedOrderOptionTitleResolver {
    fun resolve(option: ProductOption): String = option.variations
        .mapNotNull { variation -> variation.value_?.trim()?.takeIf { it.isNotEmpty() } }
        .joinToString(", ")
}
