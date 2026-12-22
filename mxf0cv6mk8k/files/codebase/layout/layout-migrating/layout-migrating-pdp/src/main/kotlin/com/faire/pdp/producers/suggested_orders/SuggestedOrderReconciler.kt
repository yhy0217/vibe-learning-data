package com.faire.pdp.producers.suggested_orders

import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.BELOW_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.COERCED_TO_AVAILABLE_UNITS
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_INDIVIDUALLY_ORDERABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_PURCHASABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.RAISED_TO_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.RAISED_TO_WHOLE_CASE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.STYLE_BELOW_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType

internal data class ReconciledSuggestedOrderRow(
    val row: SuggestedOrderRow,
    val unorderableReason: SuggestedOrderDrift?,
) {
    val isOrderable: Boolean = unorderableReason == null
}

internal fun List<ReconciledSuggestedOrderRow>.orderableRows(): List<SuggestedOrderRow> =
    asSequence().orderableRows()

internal fun Sequence<ReconciledSuggestedOrderRow>.orderableRows(): List<SuggestedOrderRow> =
    mapNotNull { if (it.isOrderable) it.row else null }.toList()

/**
 * Moves the quantities of a group to something the retailer can actually add, so a suggested order
 * does not price an order that fails at add-to-cart: up to a minimum the brand has raised since,
 * up to a whole case if the brand has changed the case size, and down to the stock that is left.
 *
 * A group rather than a row at a time, because open sizing's minimum is met by the sizes of a
 * style together. Coercing one size down to its stock can take the style under that number, and
 * the cart rejects the whole style for it, so a group that cannot meet its own minimum is left as
 * the retailer ordered it rather than trimmed into something unaddable, and every row in it is
 * reported unorderable: the cart rejects the style as a whole, so no row in it can be added on its
 * own even where that row's own stock and minimum are otherwise fine.
 *
 * A prepack needs no case of its own: its fake option's stock is the number of whole packs left,
 * its minimum is one pack and it ships one at a time, so coercing it keeps the ratio the retailer
 * ordered.
 *
 * Where nothing we could suggest is orderable the ordered quantity is left alone and the client
 * marks the row unavailable from the availability it already reads off `PdpProduct.options`. The
 * per-row verdict is returned so a card whose every row is unorderable can be dropped, and so
 * totals can omit rows add-to-cart would not charge.
 */
internal object SuggestedOrderReconciler {
    fun reconcile(
        rows: List<SuggestedOrderRow>,
        groupMinimumOrderQuantity: Long?,
        productView: SuggestedOrdersProductView,
        sectionType: SuggestedOrdersSectionType,
        retailerCartQuantities: RetailerCartQuantities?,
    ): List<ReconciledSuggestedOrderRow> {
        val unorderableReasons = rows.map {
            unorderableReason(it.listing, productView, retailerCartQuantities.quantityFor(it.listing))
        }
        unorderableReasons.filterNotNull().forEach { SuggestedOrderDriftMetric.record(it, sectionType) }

        val adjustments = adjustments(rows, unorderableReasons, productView, retailerCartQuantities)
        if (leavesStyleBelowMinimum(rows, adjustments, groupMinimumOrderQuantity)) {
            SuggestedOrderDriftMetric.record(STYLE_BELOW_MINIMUM_ORDER_QUANTITY, sectionType)
            return reconciled(rows, unorderableReasons.map { it ?: STYLE_BELOW_MINIMUM_ORDER_QUANTITY })
        }

        return reconciled(
            rows.zip(adjustments) { row, adjustment ->
                if (adjustment == null) return@zip row

                adjustment.drifts.forEach { SuggestedOrderDriftMetric.record(it, sectionType) }
                row.copy(quantity = adjustment.quantity)
            },
            unorderableReasons,
        )
    }

    fun canMeetGroupMinimum(
        rows: List<SuggestedOrderRow>,
        groupMinimumOrderQuantity: Long?,
        productView: SuggestedOrdersProductView,
        retailerCartQuantities: RetailerCartQuantities?,
    ): Boolean {
        val unorderableReasons = rows.map {
            unorderableReason(it.listing, productView, retailerCartQuantities.quantityFor(it.listing))
        }
        val adjustments = adjustments(rows, unorderableReasons, productView, retailerCartQuantities)
        return !leavesStyleBelowMinimum(rows, adjustments, groupMinimumOrderQuantity)
    }

    private fun adjustments(
        rows: List<SuggestedOrderRow>,
        unorderableReasons: List<SuggestedOrderDrift?>,
        productView: SuggestedOrdersProductView,
        retailerCartQuantities: RetailerCartQuantities?,
    ): List<Adjustment?> {
        return rows.zip(unorderableReasons) { row, unorderable ->
            if (unorderable != null) return@zip null

            row.adjusted(productView, retailerCartQuantities.quantityFor(row.listing))
        }
    }

    private fun reconciled(
        rows: List<SuggestedOrderRow>,
        unorderableReasons: List<SuggestedOrderDrift?>,
    ): List<ReconciledSuggestedOrderRow> = rows.zip(unorderableReasons) { row, unorderableReason ->
        ReconciledSuggestedOrderRow(row = row, unorderableReason = unorderableReason)
    }

    private fun leavesStyleBelowMinimum(
        rows: List<SuggestedOrderRow>,
        adjustments: List<Adjustment?>,
        groupMinimumOrderQuantity: Long?,
    ): Boolean {
        if (rows.none { it.listing.sellingMethod == PER_STYLE_MOQ }) return false
        val minimum = groupMinimumOrderQuantity ?: return false

        return adjustments.sumOf { it?.quantity ?: 0L } < minimum
    }

    /**
     * What the row would be suggested at and why, worked out without counting any of it as drift
     * so that a group left as ordered does not report adjustments the card never showed.
     *
     * Rounding runs after the minimum rather than alongside it, so a minimum that is not itself a
     * whole number of cases still lands on one. Coming down to stock last cannot undo either: a
     * row whose stock cannot cover its own minimum is already unorderable, so what is left is at
     * least the minimum and, being counted in whole cases itself, still a whole case.
     */
    private fun SuggestedOrderRow.adjusted(productView: SuggestedOrdersProductView, cartQuantity: Long): Adjustment {
        val drifts = mutableListOf<SuggestedOrderDrift>()
        var adjusted = quantity

        val minimum = MinimumOrderQuantityResolver.ownMinimumFor(listing, productView)
        if (minimum != null && adjusted < minimum) {
            adjusted = minimum
            drifts += RAISED_TO_MINIMUM_ORDER_QUANTITY
        }

        val caseSize = listing.caseSize
        if (caseSize != null && adjusted % caseSize != 0L) {
            adjusted += caseSize - (adjusted % caseSize)
            drifts += RAISED_TO_WHOLE_CASE
        }

        val orderableStock = listing.orderableStock(productView, cartQuantity)
        if (orderableStock != null && orderableStock < adjusted) {
            adjusted = orderableStock
            drifts += COERCED_TO_AVAILABLE_UNITS
        }

        return Adjustment(quantity = adjusted, drifts = drifts)
    }

    private data class Adjustment(
        val quantity: Long,
        val drifts: List<SuggestedOrderDrift>,
    )

    fun unorderableReason(
        listing: Listing,
        productView: SuggestedOrdersProductView,
        cartQuantity: Long,
    ): SuggestedOrderDrift? = when {
        !listing.isPurchasable -> OPTION_NOT_PURCHASABLE
        listing.isNotForIndividualSale -> OPTION_NOT_INDIVIDUALLY_ORDERABLE
        listing.hasStockBelowMinimumOrderQuantity(productView, cartQuantity) -> BELOW_MINIMUM_ORDER_QUANTITY
        else -> null
    }

    /** An option carrying neither a minimum nor a case size can be ordered down to a single unit. */
    fun smallestOrderableQuantity(listing: Listing, productView: SuggestedOrdersProductView): Long {
        val minimum = MinimumOrderQuantityResolver.ownMinimumFor(listing, productView) ?: 1L
        val caseSize = listing.caseSize ?: return minimum

        return (minimum + caseSize - 1L) / caseSize * caseSize
    }

    private fun Listing.hasStockBelowMinimumOrderQuantity(
        productView: SuggestedOrdersProductView,
        cartQuantity: Long,
    ): Boolean {
        val orderableStock = orderableStock(productView, cartQuantity) ?: return false

        return orderableStock < smallestOrderableQuantity(this, productView)
    }

    /**
     * Null when no stock holds the row back: either the option is not tracked, or the brand sells
     * the product past its stock, which the cart honours by skipping its stock check outright.
     *
     * A part case at the end of the stock cannot be bought, so it is not stock we can suggest.
     */
    private fun Listing.orderableStock(productView: SuggestedOrdersProductView, cartQuantity: Long): Long? {
        if (productView.allowsSalesWhenOutOfStock) return null
        val availableUnits = availableUnits?.minus(cartQuantity) ?: return null
        val caseSize = caseSize ?: return availableUnits

        return availableUnits - (availableUnits % caseSize)
    }
}
