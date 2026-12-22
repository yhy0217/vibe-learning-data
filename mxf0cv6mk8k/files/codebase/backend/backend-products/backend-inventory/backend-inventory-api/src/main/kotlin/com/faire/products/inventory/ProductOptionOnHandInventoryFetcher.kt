// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT

/**
 * On hand units at one inventory location. [managedBy] is null while the brand still reads inventory from options,
 * when the only entry holds the option-level quantities.
 */
data class LocationOnHandInventoryQuantities(
    val managedBy: InventoryLocationManagedBy?,
    val onHandsByOption: Map<OptionInventoryKey, InventoryQuantity>,
)

/**
 * Used to fetch on hand inventory units for product options.
 */
interface ProductOptionOnHandInventoryFetcher {
    /**
     * Fetches the on hand units for the given [productTokens], which should be owned by [brandToken].
     *
     * Options with no inventory row are omitted from the result.
     */
    fun getByProductTokens(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<OptionInventoryKey, InventoryQuantity>

    /**
     * Fetches the on hand units for the given [productTokens] at each of [brandToken]'s inventory locations, or a
     * single option-level entry while the brand still reads inventory from options.
     *
     * Options with no inventory row at a location are omitted from that location's entry.
     */
    fun getByProductTokensPerLocation(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): List<LocationOnHandInventoryQuantities>
}
