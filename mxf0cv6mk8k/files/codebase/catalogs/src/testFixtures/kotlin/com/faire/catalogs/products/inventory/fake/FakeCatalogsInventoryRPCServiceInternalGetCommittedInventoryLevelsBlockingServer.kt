package com.faire.catalogs.products.inventory.fake

import com.faire.catalogs.products.inventory.InternalGetCommittedInventoryLevelsRequestValidator
import com.faire.catalogs.products.inventory.getCommittedInventory
import com.faire.catalogs.products.inventory.getLocationCommittedInventories
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fixture-backed fake RPC handler for InternalGetCommittedInventoryLevels. Shares
 * [InternalGetCommittedInventoryLevelsRequestValidator] with the real catalogs action.
 *
 * Answers from the same fixture state `commitInventory` writes, so a test that seeds committed inventory
 * through [ServiceEventFixture] has one source of truth for it rather than seeding the fake separately.
 *
 * Options the fixture holds no committed inventory for are omitted rather than reported as zero or rejected,
 * matching how the real action treats an option with no inventory row.
 */
@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class FakeCatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer
@Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val requestValidator: InternalGetCommittedInventoryLevelsRequestValidator,
) : CatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer {
    override fun InternalGetCommittedInventoryLevels(
        request: InternalGetCommittedInventoryLevelsRequest,
    ): InternalGetCommittedInventoryLevelsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsInventoryRPCServiceClient::InternalGetCommittedInventoryLevels,
            request,
        )

        val productOptionTokens = requestValidator.validateRequestMetadata(request)

        return InternalGetCommittedInventoryLevelsResponse(
            committedUnitsByProductOptionToken = productOptionTokens.mapNotNull { productOptionToken ->
                serviceEventFixture.getCommittedInventory(productOptionToken)?.let { committedInventory ->
                    productOptionToken.id to committedInventory.committedQuantity.toProto()
                }
            }
                .toMap(),
            locationCommittedUnits = productOptionTokens.flatMap { productOptionToken ->
                serviceEventFixture.getLocationCommittedInventories(productOptionToken).map { committedInventory ->
                    InternalGetCommittedInventoryLevelsResponse.LocationCommittedUnits(
                        productOptionToken = productOptionToken.id,
                        inventoryLocationToken = committedInventory.inventoryLocationToken.id,
                        committedUnits = committedInventory.committedQuantity.toProto(),
                    )
                }
            },
        )
    }
}
