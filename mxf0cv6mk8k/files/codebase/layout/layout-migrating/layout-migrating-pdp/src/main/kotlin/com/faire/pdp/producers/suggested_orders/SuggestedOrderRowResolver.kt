package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_FOUND
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.PREPACK_COMPOSITION_CHANGED
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.PREPACK_NOT_PUBLISHED
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED

/**
 * Joins the lines of a previous order against today's catalog to work out what the client would
 * actually add to cart, which is where every difference between how an order was placed and how
 * the product is sold now has to be settled.
 *
 * The lines of a prepack collapse into a single row on the pack's fake option. Working out how
 * many packs those lines stand for is also how a rebuilt pack is caught: the ordered units have to
 * divide evenly into today's composition by the same whole number for every member, so a pack that
 * gained a size, lost one, or changed its ratio has no answer.
 *
 * A line with no answer — an option the product dropped, a pack that is no longer published, a
 * pack the brand rebuilt — resolves to no row rather than to a row the cart would reject, and is
 * counted as drift so the tail can be sized. Rows keep the order their lines appeared in, with a
 * pack taking the position of its first member.
 */
internal object SuggestedOrderRowResolver {
    fun rowsFor(
        items: List<PreviousOrderItem>,
        productView: SuggestedOrdersProductView,
    ): List<SuggestedOrderRow> {
        val orderedUnitsByPrepack = orderedUnitsByPrepack(items)
        val resolvedPrepacks = mutableSetOf<Token<PREPACK>>()
        return items.mapNotNull { item ->
            val prepackToken = item.prepackToken
            when {
                prepackToken == null -> optionRow(item, productView)
                resolvedPrepacks.add(prepackToken) -> prepackRow(
                    orderedUnitsByOption = orderedUnitsByPrepack.getValue(prepackToken),
                    prepackToken = prepackToken,
                    productView = productView,
                )
                else -> null
            }
        }
    }

    private fun optionRow(
        item: PreviousOrderItem,
        productView: SuggestedOrdersProductView,
    ): SuggestedOrderRow? {
        val option = productView.optionsByToken[item.productOptionToken] ?: return dropped(OPTION_NOT_FOUND)

        return SuggestedOrderRow(listing = option, quantity = item.quantity)
    }

    private fun prepackRow(
        orderedUnitsByOption: Map<Token<PRODUCT_OPTION>, Long>,
        prepackToken: Token<PREPACK>,
        productView: SuggestedOrdersProductView,
    ): SuggestedOrderRow? {
        val prepack = productView.prepacksByToken[prepackToken] ?: return dropped(PREPACK_NOT_PUBLISHED)
        val quantity = packQuantity(orderedUnitsByOption, prepack.memberQuantities)
            ?: return dropped(PREPACK_COMPOSITION_CHANGED)

        return SuggestedOrderRow(listing = prepack, quantity = quantity)
    }

    private fun dropped(drift: SuggestedOrderDrift): SuggestedOrderRow? {
        SuggestedOrderDriftMetric.record(drift, PREVIOUSLY_ORDERED)
        return null
    }

    /** Null when the ordered units are not a whole number of packs of today's composition. */
    private fun packQuantity(
        orderedUnitsByOption: Map<Token<PRODUCT_OPTION>, Long>,
        memberQuantities: Map<Token<PRODUCT_OPTION>, Long>,
    ): Long? {
        if (orderedUnitsByOption.keys != memberQuantities.keys) return null

        val packQuantities = orderedUnitsByOption.map { (optionToken, orderedUnits) ->
            val unitsPerPack = memberQuantities.getValue(optionToken)
            if (orderedUnits % unitsPerPack != 0L) return null
            orderedUnits / unitsPerPack
        }
        return packQuantities.distinct().singleOrNull()?.takeIf { it > 0L }
    }

    fun orderedUnitsByPrepack(
        items: List<PreviousOrderItem>,
    ): Map<Token<PREPACK>, Map<Token<PRODUCT_OPTION>, Long>> = items
        .mapNotNull { item -> item.prepackToken?.let { it to item } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, prepackItems) ->
            prepackItems.groupingBy { it.productOptionToken }
                .fold(0L) { units, item -> units + item.quantity }
        }
}
