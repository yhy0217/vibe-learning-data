package com.faire.pdp.producers.suggested_orders

import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ

/**
 * Works out the minimum a suggested-order row has to meet, which reconciliation and grouping have
 * to agree on: a group that displays one number while the row beside it was reconciled against
 * another describes an order the cart rejects.
 *
 * An option carries the product's minimum unless it has one of its own, and open sizing's is met
 * by combining the sizes of a style rather than by any one row.
 */
internal object MinimumOrderQuantityResolver {
    /** Null when the row is not held to a minimum by itself. */
    fun ownMinimumFor(listing: Listing, productView: SuggestedOrdersProductView): Long? {
        return if (listing.sellingMethod == PER_STYLE_MOQ) null else carriedMinimumFor(listing, productView)
    }

    /** The number the group a row lands in displays, met by that group's rows together. */
    fun groupMinimumFor(listing: Listing, productView: SuggestedOrdersProductView): Long? {
        return if (listing.sellingMethod == PER_STYLE_MOQ) {
            productView.openSizingMinimumOrderQuantity
        } else {
            carriedMinimumFor(listing, productView)
        }
    }

    private fun carriedMinimumFor(listing: Listing, productView: SuggestedOrdersProductView): Long? {
        return listing.minimumOrderQuantity ?: productView.productMinimumOrderQuantity
    }
}
