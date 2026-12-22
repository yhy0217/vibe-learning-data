// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity.Quantity

/**
 * On-hand, committed, and available quantities for one product option.
 *
 * Available is on-hand minus committed, or untracked when on-hand is untracked.
 */
data class BackendOptionInventoryQuantities(
    val onHand: InventoryQuantity,
    val committed: Quantity,
) {
    val available: InventoryQuantity
        get() = when (onHand) {
            is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            is Quantity -> onHand - committed
        }
}

/**
 * One on-hand quantity from the paginated by-product read, returned in a [List] rather than a [Map] keyed by option
 * token because paging makes order part of the contract: rows come back sorted by [inventoryKey], and the last row's
 * key is the cursor for the next page.
 *
 * [inventoryKey] carries the product token alongside the option token because that pair is what both sources sort
 * and seek on, so a row holding the option token alone could not be handed back as a cursor.
 */
data class BackendOptionOnHandInventoryQuantityRow(
    val inventoryKey: OptionInventoryKey,
    val onHand: InventoryQuantity,
)

/**
 * Read-only counterpart of the catalogs inventory router. Reads each option's quantities from the source its
 * brand's multi-location inventory migration phase reads from.
 *
 * These reads return a single location's stock. For the total available across all of a brand's locations, which is
 * what retailers can buy, use [ProductOptionAvailableInventoryFetcher].
 *
 * Options with no inventory row are omitted from the result, except that [getQuantitiesInSession] at a FAIRE-managed
 * location of a brand that reads from locations returns a value for every option the brand owns: one with no row reads
 * as zero on hand and zero committed because the warehouse holds none of it.
 *
 * @throws com.faire.api.NotFoundException from [getBrandLocationQuantitiesInSession] and [getQuantitiesInSession] if a
 * product option does not exist. The paginated by-product read does not resolve products, so it returns no rows for
 * one that does not exist.
 */
interface BackendInventoryServiceRouter {
    fun getBrandLocationQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities>

    fun getQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities>

    /**
     * Callers should validate that every token in [productTokens] belongs to [brandToken]. Only the location-level
     * source filters on it; the option-level tables carry a `brand_token` column but no index involves it, so the
     * option-level query matches on product token alone. A product owned by another brand therefore returns no rows
     * from the location-level source but its owning brand's rows from the option-level one.
     *
     * A product's option fan-out has no ceiling, so [limit] is required: read a page at a time and repeat with
     * [after] set to the last returned row's key.
     */
    fun getOnHandQuantitiesForBrandProductsPaginatedInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
        limit: Int,
        after: OptionInventoryKey? = null,
    ): List<BackendOptionOnHandInventoryQuantityRow>
}
