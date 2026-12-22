package com.faire.catalogs.products.inventory.fake

import com.faire.catalogs.products.inventory.InternalGetInventoryLocationsRequestValidator
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.catalogs.products.inventory.sortedForDisplay
import com.faire.catalogs.products.inventory.toProto
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class FakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
@Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val requestValidator: InternalGetInventoryLocationsRequestValidator,
) : CatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer {
    override fun InternalGetInventoryLocations(
        request: InternalGetInventoryLocationsRequest,
    ): InternalGetInventoryLocationsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsInventoryRPCServiceClient::InternalGetInventoryLocations,
            request,
        )

        val brandToken = requestValidator.validateRequestMetadata(request)

        return InternalGetInventoryLocationsResponse(
            inventoryLocations = serviceEventFixture.getInventoryLocations(brandToken)
                .map { location ->
                    InventoryLocation(
                        inventoryLocationToken = location.token.id,
                        displayName = location.displayName,
                        brandShippingOriginToken = location.brandShippingOriginToken?.id,
                        managedBy = location.managedBy.toProto(),
                    )
                }
                .filter { request.managedBy == null || it.managedBy == request.managedBy }
                .sortedForDisplay(),
        )
    }
}
