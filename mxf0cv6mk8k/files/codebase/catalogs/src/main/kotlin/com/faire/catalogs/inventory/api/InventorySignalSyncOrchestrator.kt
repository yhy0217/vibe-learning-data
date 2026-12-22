package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product.ProductCreationSource

/** Post-commit inventory-signal recompute hook for interactive brand-user inventory edits. */
interface InventorySignalSyncOrchestrator {
    /**
     * Recomputes inventory signals for [productToken] in its OWN short transaction, AFTER the
     * caller's write transaction has committed. Gated by kill-switch, source whitelist, and bulk
     * threshold. Never throws — a failure is logged + metered and returns `false` (the async
     * listener path is the safety net). Returns `true` only if the recompute actually ran.
     */
    fun maybeRecomputeAfterCommit(
        productToken: Token<PRODUCT>,
        touchedOptionTokens: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource?,
    ): Boolean
}
