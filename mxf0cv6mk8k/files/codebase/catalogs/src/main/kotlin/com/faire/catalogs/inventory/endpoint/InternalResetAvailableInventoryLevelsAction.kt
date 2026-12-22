package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
@Singleton
internal class InternalResetAvailableInventoryLevelsAction @Inject internal constructor(
    private val internalResetOnHandInventoryApiHelper: LocalInternalResetAvailableInventoryActionHelper,
) : WebAction,
    CatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer {

    @ShopIntegrationAccess
    @BackendAccess
    @LogRequest
    override fun InternalResetAvailableInventoryLevels(
        request: InternalResetAvailableInventoryLevelsRequest,
    ): InternalResetAvailableInventoryLevelsResponse {
        return internalResetOnHandInventoryApiHelper.resetAvailableInventoryLevels(request)
    }
}
