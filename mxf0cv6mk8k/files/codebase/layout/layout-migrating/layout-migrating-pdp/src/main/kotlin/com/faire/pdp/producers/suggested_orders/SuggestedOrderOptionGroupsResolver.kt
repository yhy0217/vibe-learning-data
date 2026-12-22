package com.faire.pdp.producers.suggested_orders

import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ

internal data class SuggestedOrderOptionGroupSpec(
    val title: String,
    val minimumOrderQuantity: Long?,
    val rows: List<SuggestedOrderRow>,
)

/**
 * Splits the rows of a suggested order into the groups the sheet renders, one per minimum the
 * retailer has to meet.
 *
 * Open sizing is the only selling method whose minimum is shared between rows, met by combining
 * sizes of one style, and it is the reason groups exist at all: merging two open-sizing styles
 * under one minimum would let sizes of one style pay for the other. Prepack, case and by-the-item
 * rows each meet their own minimum, so a group only carries the number they display.
 *
 * Splitting by style is therefore worth it only when the styles differ, and it is all or nothing:
 * either every row shares a constraint and they collapse into one group under the section's own
 * title, or each style gets a group of its own titled with the style. A partial collapse would
 * leave a section-titled group beside a style-titled one, which reads as though the first group's
 * rows belonged to no style.
 *
 * One style can still hold rows that meet different minimums — a pack's own minimum is one pack
 * while its members carry the product's, and both wear the style name of the member the catalog
 * built the pack's fake option from. Those get a group each so that no group displays a number
 * that is wrong for a row inside it, at the cost of repeating the style title.
 *
 * Prepacks need no case of their own. A pack's fake option carries `PREPACK` and a minimum of one
 * pack, so packs of different styles collapse together when nothing else on the order disagrees.
 */
internal object SuggestedOrderOptionGroupsResolver {
    fun resolve(
        rows: List<SuggestedOrderRow>,
        productView: SuggestedOrdersProductView,
        sectionTitle: String,
    ): List<SuggestedOrderOptionGroupSpec> {
        if (isCollapsible(rows, productView)) {
            return listOf(
                SuggestedOrderOptionGroupSpec(
                    title = sectionTitle,
                    minimumOrderQuantity = MinimumOrderQuantityResolver.groupMinimumFor(rows.first().listing, productView),
                    rows = rows,
                ),
            )
        }

        return rows.groupBy { GroupKey(it.listing.styleName, MinimumOrderQuantityResolver.groupMinimumFor(it.listing, productView)) }
            .map { (key, groupRows) ->
                SuggestedOrderOptionGroupSpec(
                    title = key.styleName ?: sectionTitle,
                    minimumOrderQuantity = key.minimumOrderQuantity,
                    rows = groupRows.sortedBy { it.listing.sizeSortIndex },
                )
            }
    }

    /**
     * A group displays one minimum, so rows of a style that meet different ones cannot share it.
     * The selling method is deliberately not part of the key: rows that meet the same minimum are
     * met the same way as far as the sheet shows, and splitting on it would leave two groups under
     * one style title displaying the same number.
     */
    private data class GroupKey(
        val styleName: String?,
        val minimumOrderQuantity: Long?,
    )

    private fun isCollapsible(
        rows: List<SuggestedOrderRow>,
        productView: SuggestedOrdersProductView,
    ): Boolean = rows.none { it.listing.sellingMethod == PER_STYLE_MOQ } &&
        rows.distinctBy { it.listing.sellingMethod to MinimumOrderQuantityResolver.groupMinimumFor(it.listing, productView) }.size == 1
}
