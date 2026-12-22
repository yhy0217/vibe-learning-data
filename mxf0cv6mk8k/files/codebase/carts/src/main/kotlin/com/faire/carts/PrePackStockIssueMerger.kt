package com.faire.carts

import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED

internal object PrePackStockIssueMerger {
    fun shouldAddPackLevelStockIssue(currentIssues: Collection<CartItemIssue>, maxFillablePrepacks: Long): Boolean {
        val compositionChangedIssue = currentIssues.singleOrNull()?.takeIf { it.reason == PRE_PACK_COMPOSITION_CHANGED }
            ?: return currentIssues.isEmpty()
        return (compositionChangedIssue.suggestedQuantity ?: 0L) > maxFillablePrepacks
    }
}
