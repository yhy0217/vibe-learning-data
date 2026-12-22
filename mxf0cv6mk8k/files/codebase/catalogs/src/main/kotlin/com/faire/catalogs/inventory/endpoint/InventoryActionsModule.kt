package com.faire.catalogs.inventory.endpoint

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object InventoryActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdjustInventoryUnitsAction>())
        install(WebActionModule.create<AdminClearBrandProductInventoryAction>())
        install(WebActionModule.create<GetOptionInventoriesAction>())
        install(WebActionModule.create<GetOptionInventoriesByTokensAction>())
        install(WebActionModule.create<GetProductInventoryCsvMappingAction>())
        install(WebActionModule.create<InternalFindOrCreateFaireInventoryLocationAction>())
        install(WebActionModule.create<InternalGetCommittedInventoryLevelsAction>())
        install(WebActionModule.create<InternalGetInventoryLocationsAction>())
        install(WebActionModule.create<InternalResetAvailableInventoryLevelsAction>())
        install(WebActionModule.create<InternalResetOnHandInventoryLevelsAction>())
        install(WebActionModule.create<ResetInventoryUnitsAction>())
        install(WebActionModule.create<UpdateOptionInventoriesAction>())
        install(WebActionModule.create<UpdateProductInventoryAction>())
        install(WebActionModule.create<UploadProductInventoryCsvAction>())
    }
}
