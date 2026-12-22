package com.faire.catalogs.actions.definitions.inventory

import com.faire.catalogs.actions.definitions.CatalogsMigratingInventoryAction
import com.faire.proto.data.GetOptionInventoriesByTokenRequest
import com.faire.proto.data.GetOptionInventoriesByTokenResponse

/**
 * Migrating action for retrieving a series of options by option tokens with their inventory
 */
interface GetOptionInventoriesByTokensMigratingAction : CatalogsMigratingInventoryAction {
    fun getOptionInventoriesByTokens(request: GetOptionInventoriesByTokenRequest): GetOptionInventoriesByTokenResponse
}
