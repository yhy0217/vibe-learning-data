package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.inventory.InternalResetOnHandInventoryLevelsRequestValidator
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

// singleton to avoid creating needless instances
private val internalResetOnHandInventoryLevelsResponse = InternalResetOnHandInventoryLevelsResponse()

/**
 * Brand-scoped, multi-product counterpart to [ResetInventoryUnitsAction], for callers whose batch spans
 * several products.
 *
 * `@BackendAccess` only, unlike [InternalResetAvailableInventoryLevelsAction]. Add `@ShopIntegrationAccess`
 * when a shop-integration caller exists, not before.
 */
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
@Singleton
internal class InternalResetOnHandInventoryLevelsAction @Inject internal constructor(
    private val localInventoryServiceClient: LocalInventoryServiceClient,
    private val requestValidator: InternalResetOnHandInventoryLevelsRequestValidator,
) : WebAction,
    CatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer {

    @EndpointPriority(priority = Priority.CRITICAL)
    @BackendAccess
    @LogRequest
    override fun InternalResetOnHandInventoryLevels(
        request: InternalResetOnHandInventoryLevelsRequest,
    ): InternalResetOnHandInventoryLevelsResponse {
        val validatedRequest = requestValidator.validateRequestMetadata(request)

        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = validatedRequest.idempotenceToken,
            quantities = validatedRequest.quantities,
            changeSource = validatedRequest.changeSource,
        )

        return internalResetOnHandInventoryLevelsResponse
    }
}
