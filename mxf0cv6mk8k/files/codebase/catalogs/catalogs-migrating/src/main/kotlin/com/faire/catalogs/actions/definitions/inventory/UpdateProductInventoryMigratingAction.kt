package com.faire.catalogs.actions.definitions.inventory

import com.faire.catalogs.actions.definitions.CatalogsMigratingInventoryAction
import com.faire.proto.data.UpdateInventoryRequest
import com.faire.proto.data.UpdateInventoryResponse

/**
 * Migrating action for updating the inventory for a specific product.
 */
interface UpdateProductInventoryMigratingAction : CatalogsMigratingInventoryAction {
    fun updateProductInventory(productToken: String, request: UpdateInventoryRequest): UpdateInventoryResponse
}
