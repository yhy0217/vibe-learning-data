package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation

/**
 * Reads the inventory of product options combined across all inventory locations,
 * regardless of the brand's inventory migration phase.
 */
interface CombinedInventoryQuantityReader {
    fun getCombinedQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities>

    /**
     * Combined available quantity for every one of [productOptionTokens], in one read. Options with no inventory row
     * are [InventoryQuantity.Untracked], so callers can use `getValue` for any requested token.
     */
    fun getCombinedAvailableQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val quantitiesByOption = getCombinedQuantitiesInSession(session, productOptionTokens)
        return productOptionTokens.associateWith { token ->
            quantitiesByOption[token]?.available ?: InventoryQuantity.Untracked
        }
    }

    /**
     * Options with no inventory row are omitted from the result.
     */
    fun getCombinedAvailableInventoryInfoInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryInformation>
}
