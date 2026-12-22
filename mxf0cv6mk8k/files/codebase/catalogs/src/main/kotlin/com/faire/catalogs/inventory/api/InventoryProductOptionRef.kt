package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Narrow read-only view of a product option for inventory operations: identity (tokens) and option
 * states only (lifecycle, sale/backorder signals, and related flags).
 *
 * Inventory uses this type so catalogs-inventory does not depend on DbCatalogProductOption, which
 * catalogs-products owns. Quantity fields live on inventory tables, not on this projection.
 */
data class InventoryProductOptionRef(
    val token: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val states: InventoryProductOptionStates,
)
