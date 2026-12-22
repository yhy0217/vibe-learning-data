package com.faire.catalogs.actions.definitions.inventory

import com.faire.catalogs.actions.definitions.CatalogsMigratingInventoryAction
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.proto.data.UpdateOptionInventoriesResponse

/**
 * Migrating action for updating a series of options, potentially in different products.
 */
interface UpdateOptionInventoriesMigratingAction : CatalogsMigratingInventoryAction {
    fun updateOptionInventories(request: UpdateOptionInventoriesRequest): UpdateOptionInventoriesResponse
}
