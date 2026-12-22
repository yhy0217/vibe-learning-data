package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.inventory.InternalGetInventoryLocationsRequestValidator
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.ShippingAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
@Singleton
internal class InternalGetInventoryLocationsAction @Inject internal constructor(
    private val localInventoryServiceClient: LocalInventoryServiceClient,
    private val requestValidator: InternalGetInventoryLocationsRequestValidator,
) : WebAction,
    CatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer {

    @EndpointPriority(priority = Priority.LOW)
    @ShippingAccess
    @LogRequest
    override fun InternalGetInventoryLocations(
        request: InternalGetInventoryLocationsRequest,
    ): InternalGetInventoryLocationsResponse {
        val brandToken = requestValidator.validateRequestMetadata(request)

        return InternalGetInventoryLocationsResponse(
            inventoryLocations = localInventoryServiceClient.getInventoryLocations(brandToken, request.managedBy),
        )
    }
}
