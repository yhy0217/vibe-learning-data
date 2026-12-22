package com.faire.pdp.producers.suggested_orders

import com.faire.proto.data.ProductOption

/**
 * Names a listing by the variations that tell it apart from its siblings, e.g. `"Red Front chest
 * XS"`, for the summary line on a previously ordered card.
 *
 * The catalog's own display name is not that: it joins the same values with `" / "`, and on the
 * synthetic option behind a prepack it is only the pack's description, so a pack would be named
 * without the style it belongs to. Values are joined in the order the brand arranged its variations
 * in, which the catalog has already sorted `ProductOption.variations` into, so size lands last.
 *
 * Empty for a product with no variants, which has one option carrying no variations at all.
 */
object VariationsLabelResolver {
    fun resolve(option: ProductOption): String = option.variations
        .mapNotNull { variation -> variation.value_?.trim()?.takeIf { it.isNotEmpty() } }
        .joinToString(" ")
}
