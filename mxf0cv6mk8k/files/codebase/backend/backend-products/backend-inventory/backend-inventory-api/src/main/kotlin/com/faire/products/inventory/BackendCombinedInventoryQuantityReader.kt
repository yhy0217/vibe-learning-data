// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation

/**
 * Reads the inventory of product options combined across all inventory locations,
 * regardless of the brand's inventory migration phase.
 */
interface BackendCombinedInventoryQuantityReader {
    /**
     * Options with no inventory row, such as newly created options that have not been replicated yet,
     * are omitted from the result.
     */
    fun getCombinedAvailableInventoryInfoInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryInformation>
}
