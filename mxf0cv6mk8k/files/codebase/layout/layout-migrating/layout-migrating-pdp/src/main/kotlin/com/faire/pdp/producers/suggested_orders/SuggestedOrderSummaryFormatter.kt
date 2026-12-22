package com.faire.pdp.producers.suggested_orders

import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Writes the line under a previously ordered card's date that tells the retailer what that order
 * was, e.g. `"Red XS (2), Red S (3), Red M (3)"`.
 *
 * Quantities are the ones ordered rather than the ones the sheet reconciles them to, since the line
 * describes a past order.
 *
 * Every row the retailer would add to cart gets an entry, whatever the product's selling method, so
 * an open-sizing style spends an entry per size and a previously ordered prepack reads as the one
 * pack it is bought as — `"Red 3-2-1; S-L (2)"`. Entries follow the order the reorder sheet lists
 * its rows in, and clients truncate the line to the width of the card.
 *
 * A row is named by its variations rather than by the catalog's display name, so that the values
 * run together as one name — `"Red XS"` rather than `"Red / XS"` — since the line is already
 * punctuated by the commas between entries. A product with no variants has nothing to name its
 * rows by, so the line is the number of items in the order rather than a named entry.
 */
@Singleton
internal class SuggestedOrderSummaryFormatter @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun format(groups: List<SuggestedOrderOptionGroupSpec>): String {
        val rows = groups.flatMap { it.rows }
        if (rows.isEmpty()) return ""

        if (rows.all { it.listing.variationsLabel.isBlank() }) {
            return stringTranslator.get(
                "pdp.suggested_orders.order_summary.item_count",
                mapOf("count" to rows.sumOf { it.quantity }),
            )
        }

        return rows.joinToString(", ") { row ->
            stringTranslator.get(
                "pdp.suggested_orders.order_summary.entry",
                mapOf("label" to row.listing.variationsLabel, "quantity" to row.quantity),
            )
        }
    }
}
