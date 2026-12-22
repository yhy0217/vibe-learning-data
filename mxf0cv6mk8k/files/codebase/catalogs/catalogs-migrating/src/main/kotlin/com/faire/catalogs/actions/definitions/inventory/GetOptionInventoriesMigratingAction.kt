package com.faire.catalogs.actions.definitions.inventory

import com.faire.catalogs.actions.definitions.CatalogsMigratingInventoryAction
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesResponse

/**
 * Migrating action for retrieving a series of options with their inventory
 */
interface GetOptionInventoriesMigratingAction : CatalogsMigratingInventoryAction {
    fun getOptionInventories(request: GetOptionInventoriesRequest): GetOptionInventoriesResponse
}
