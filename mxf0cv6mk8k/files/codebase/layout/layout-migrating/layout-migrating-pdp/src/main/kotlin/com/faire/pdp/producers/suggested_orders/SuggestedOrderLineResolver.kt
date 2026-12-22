package com.faire.pdp.producers.suggested_orders

import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing

internal data class SuggestedOrderLine(
    val listing: Listing,
    val quantity: Long,
)

/**
 * Expands the rows of a suggested order into the cart lines adding it would create, since the cart
 * rounds a promo once per line and adding a prepack writes a cart item per member.
 */
internal object SuggestedOrderLineResolver {
    fun linesFor(
        rows: List<SuggestedOrderRow>,
        productView: SuggestedOrdersProductView,
    ): List<SuggestedOrderLine> = rows.flatMap { row ->
        val listing = row.listing
        val memberLines = (listing as? Listing.Prepack)?.let { memberLines(it, row.quantity, productView) }

        memberLines ?: listOf(SuggestedOrderLine(listing = listing, quantity = row.quantity))
    }

    /** Null when any member is no longer priced on the product, leaving the pack's own price. */
    private fun memberLines(
        prepack: Listing.Prepack,
        packQuantity: Long,
        productView: SuggestedOrdersProductView,
    ): List<SuggestedOrderLine>? = prepack.memberQuantities.map { (optionToken, unitsPerPack) ->
        val member = productView.optionsByToken[optionToken] ?: return null
        if (member.wholesalePrice == null) return null

        SuggestedOrderLine(listing = member, quantity = packQuantity * unitsPerPack)
    }
}
