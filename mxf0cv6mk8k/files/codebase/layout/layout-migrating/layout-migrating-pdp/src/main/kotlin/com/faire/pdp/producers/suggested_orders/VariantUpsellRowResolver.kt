package com.faire.pdp.producers.suggested_orders

import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ

private const val SUGGESTED_STYLE_COUNT = 2
private const val MINIMUM_SUGGESTED_OPTION_COUNT = 2

internal object VariantUpsellRowResolver {
    fun rowsFor(
        ranking: VariantUpsellRanking,
        productView: SuggestedOrdersProductView,
        retailerCartQuantities: RetailerCartQuantities?,
    ): List<SuggestedOrderRow>? {
        val styles = ranking.styles.mapNotNull { style ->
            style.options
                .mapNotNull { option ->
                    productView.listingFor(option)
                        ?.takeIf { it.isForSale(productView, retailerCartQuantities) }
                }
                .ifEmpty { null }
        }

        val sizeCount = ranking.sizeCount
        val rows = if (sizeCount == null) {
            styles.asSequence()
                .take(SUGGESTED_STYLE_COUNT)
                .map { style ->
                    val listing = style.first()
                    SuggestedOrderRow(
                        listing = listing,
                        quantity = SuggestedOrderReconciler.smallestOrderableQuantity(listing, productView),
                    )
                }
                .toList()
        } else {
            val hasColors = styles.any { it.first().styleName != null }
            styles.asSequence()
                .map { style -> suggestedSizeRows(style, sizeCount, productView) }
                .filter { suggested ->
                    suggested.isNotEmpty() && suggested.canMeetGroupMinimums(productView, retailerCartQuantities)
                }
                .take(if (hasColors) SUGGESTED_STYLE_COUNT else 1)
                .flatMap { suggested -> suggested.sortedBy { it.listing.sizeSortIndex } }
                .toList()
        }

        return rows.takeIf { hasEnoughSuggested(it) }
    }

    private fun suggestedSizeRows(
        style: List<Listing>,
        sizeCount: Int,
        productView: SuggestedOrdersProductView,
    ): List<SuggestedOrderRow> {
        val suggested = style.take(sizeCount)
        if (suggested.isEmpty()) return listOf()

        val quantities = if (suggested.any { it.sellingMethod == PER_STYLE_MOQ }) {
            openSizingQuantities(suggested.size, productView.openSizingMinimumOrderQuantity)
        } else {
            suggested.map { SuggestedOrderReconciler.smallestOrderableQuantity(it, productView) }
        }
        return suggested.zip(quantities) { listing, quantity ->
            SuggestedOrderRow(listing = listing, quantity = quantity)
        }
    }

    private fun openSizingQuantities(sizeCount: Int, styleMinimum: Long?): List<Long> {
        val minimum = styleMinimum ?: return List(sizeCount) { 1L }
        val base = minimum / sizeCount
        val remainder = minimum % sizeCount

        return List(sizeCount) { index -> maxOf(base + if (index < remainder) 1L else 0L, 1L) }
    }

    fun hasEnoughSuggested(rows: List<SuggestedOrderRow>): Boolean {
        if (rows.none { it.listing.styleName != null }) return rows.size >= MINIMUM_SUGGESTED_OPTION_COUNT

        return rows.distinctBy { it.listing.styleName }.size >= SUGGESTED_STYLE_COUNT
    }
}

private fun List<SuggestedOrderRow>.canMeetGroupMinimums(
    productView: SuggestedOrdersProductView,
    retailerCartQuantities: RetailerCartQuantities?,
): Boolean {
    return groupBy { MinimumOrderQuantityResolver.groupMinimumFor(it.listing, productView) }
        .all { (groupMinimum, rows) ->
            SuggestedOrderReconciler.canMeetGroupMinimum(rows, groupMinimum, productView, retailerCartQuantities)
        }
}

private fun Listing.isForSale(
    productView: SuggestedOrdersProductView,
    retailerCartQuantities: RetailerCartQuantities?,
): Boolean {
    val cartQuantity = retailerCartQuantities.quantityFor(this)
    return SuggestedOrderReconciler.unorderableReason(this, productView, cartQuantity) == null
}

private fun SuggestedOrdersProductView.listingFor(option: RankedOption): Listing? {
    return when (option.token.type()) {
        PRODUCT_OPTION -> optionsByToken[option.token.id.toToken()]
        PREPACK -> prepacksByToken[option.token.id.toToken()]
        else -> null
    }
}
