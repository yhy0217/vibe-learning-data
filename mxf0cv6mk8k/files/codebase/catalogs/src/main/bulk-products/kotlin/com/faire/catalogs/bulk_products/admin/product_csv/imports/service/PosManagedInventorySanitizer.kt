@file:TagProductArea(ProductArea.CSV_IMPORT)

package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product

/**
 * Strips imported inventory from a bulk-imported [Product] when the brand's inventory is managed by
 * an external POS (e.g. Shopify inventory sync).
 *
 * Why: for a Shopify-sync brand, Shopify is the source of truth for available units. A bulk catalog
 * upload that carries an "Available Units" column would otherwise overwrite the Shopify-synced value.
 * When Shopify holds 0 but the upload carries a positive number, that overwrite creates a false
 * in-stock state and a retailer can place an order for an out-of-stock item — the next Shopify pull
 * only fires when Shopify-side inventory *changes*, so a 0-that-stays-0 never re-corrects the bad
 * value (FD-346082).
 *
 * How: the available quantity is removed per option, with different handling for create vs. update
 * because catalogs treats the two differently:
 *  - Existing options (a non-null token → catalogs *updates* the option) keep their POS-synced
 *    inventory: catalogs only resets available units on update when the field is non-null, so
 *    clearing it leaves the Shopify value untouched.
 *  - New options (no token → catalogs *creates* the option) are forced to 0 (tracked, OOS) rather
 *    than left null, because catalogs treats a null available quantity on creation as "untracked"
 *    (always purchasable). Forcing 0 keeps a brand-new option un-orderable until Shopify sync
 *    populates the real quantity.
 */
internal object PosManagedInventorySanitizer {
    private const val NEW_OPTION_AVAILABLE_UNITS = 0L

    /** True when any option in [product] carries an imported available-units value. */
    fun hasImportedInventory(product: Product): Boolean =
        product.options.any { it.availableUnits != null }

    /** Returns a copy of [product] with imported available units removed (see class docs). */
    fun stripImportedInventory(product: Product): Product =
        product.copy(
            options = product.options.map { option ->
                option.copy(
                    availableUnits = if (option.token == null) NEW_OPTION_AVAILABLE_UNITS else null,
                )
            },
        )
}
