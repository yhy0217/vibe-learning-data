package com.faire.pdp.producers.suggested_orders

/**
 * One row of a suggested order: something the retailer can add to cart, and how much of it.
 *
 * Rows sit between the lines of a previous order and the section, so everything the card is built
 * from — totals, images, the summary, the option groups — is derived from what the retailer would
 * actually add rather than from what they once ordered.
 */
internal data class SuggestedOrderRow(
    val listing: SuggestedOrdersProductView.Listing,
    /** Counted in whatever [listing] is sold as, so whole packs on a prepack row. */
    val quantity: Long,
)
