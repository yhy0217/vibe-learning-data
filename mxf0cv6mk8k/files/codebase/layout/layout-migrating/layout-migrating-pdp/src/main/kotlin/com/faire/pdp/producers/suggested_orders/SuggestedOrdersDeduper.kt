package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder

/**
 * Collapses previous orders that would look the same on the card to the most recent of each
 * option-set, so two indistinguishable dates do not take two slots of the cap.
 *
 * Identity matches the rows [SuggestedOrderRowResolver.rowsFor] would emit: each loose line is
 * kept in encounter order, and the members of a prepack collapse into one row at the first
 * member, folding later lines of that pack by option token the same way the resolver does.
 * Orders arrive newest first, so the first of a duplicate group is the one to keep.
 */
internal object SuggestedOrdersDeduper {
    fun mostRecentDistinct(orders: List<PreviousOrder>): List<PreviousOrder> =
        orders.distinctBy { optionSetKey(it) }

    private fun optionSetKey(order: PreviousOrder): List<OptionSetLineKey> {
        val items = order.items
        val orderedUnitsByPrepack = SuggestedOrderRowResolver.orderedUnitsByPrepack(items)
        val resolvedPrepacks = mutableSetOf<Token<PREPACK>>()
        return items.mapNotNull { item ->
            val prepackToken = item.prepackToken
            when {
                prepackToken == null -> LooseLineKey(
                    productOptionToken = item.productOptionToken,
                    quantity = item.quantity,
                )
                resolvedPrepacks.add(prepackToken) -> PackLineKey(
                    prepackToken = prepackToken,
                    memberUnits = orderedUnitsByPrepack.getValue(prepackToken),
                )
                else -> null
            }
        }
    }

    private sealed interface OptionSetLineKey

    private data class LooseLineKey(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    ) : OptionSetLineKey

    private data class PackLineKey(
        val prepackToken: Token<PREPACK>,
        val memberUnits: Map<Token<PRODUCT_OPTION>, Long>,
    ) : OptionSetLineKey
}
