package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Provides a simple mechanism to recompute the state of product options after inventory changes.
 */
interface InventoryProductOptionStateRecomputer {
    /**
     * Recomputes the state for the given product options.
     * @param productToken The owning product for all [optionTokens]
     * @param optionTokens The product option tokens to recompute state for
     */
    fun recomputeStateForOptions(productToken: Token<PRODUCT>, optionTokens: Set<Token<PRODUCT_OPTION>>)
}
