package com.faire.catalogs.actions.definitions.inventory

import com.faire.catalogs.actions.definitions.CatalogsMigratingInventoryAction
import com.faire.catalogs.proto.inventory.AdminClearBrandInventoryResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

/**
 * Migrating action for an admin to clear active products' inventory for a specific brand.
 */
interface AdminClearBrandProductInventoryMigratingAction : CatalogsMigratingInventoryAction {
    fun clearBrandProductInventory(brandToken: Token<BRAND>): AdminClearBrandInventoryResponse
}
