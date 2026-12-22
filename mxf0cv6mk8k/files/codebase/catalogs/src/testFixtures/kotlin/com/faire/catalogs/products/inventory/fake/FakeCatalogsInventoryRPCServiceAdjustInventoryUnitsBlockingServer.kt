package com.faire.catalogs.products.inventory.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.getProductOptions
import com.faire.catalogs.products.inventory.adjustCommittedInventory
import com.faire.catalogs.products.inventory.adjustOnHandInventory
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.catalogs.proto.inventory.AdjustInventoryResponse
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryAdjustment.Adjustment.Companion.toData
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class FakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer @Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
) : CatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer {
    override fun AdjustInventoryUnits(request: AdjustInventoryUnitsRequest): AdjustInventoryResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits, request)

        val productOptions = serviceEventFixture.getProductOptions(request.adjustments.keys.mapToSet { it.toToken() })
        for ((token, adjustments) in request.adjustments) {
            val optionToken = token.toToken<PRODUCT_OPTION>()
            val productOptionEvent = productOptions[optionToken]
                ?: throw notFound(message = "Product option $optionToken not found in product options")
            val brandToken = productOptionEvent.brandToken
            val productToken = productOptionEvent.productToken

            val brandLocationToken = serviceEventFixture.getInventoryLocations(brandToken)
                .singleOrNull { it.managedBy == InventoryLocationManagedBy.BRAND }
                ?.token
                ?.id
            val brandLocationAdjustments = adjustments.locationAdjustments
                .filter { brandLocationToken != null && it.inventoryLocationToken == brandLocationToken }
            val onHandAdjustments = listOfNotNull(adjustments.onHand) + brandLocationAdjustments.mapNotNull { it.onHand }
            val committedAdjustments =
                listOfNotNull(adjustments.committed) + brandLocationAdjustments.mapNotNull { it.committed }

            for (onHand in onHandAdjustments) {
                serviceEventFixture.adjustOnHandInventory(
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = optionToken,
                    adjustment = onHand.toData(),
                )
            }

            for (committed in committedAdjustments) {
                serviceEventFixture.adjustCommittedInventory(
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = optionToken,
                    adjustment = committed.toData(),
                )
            }
        }

        return AdjustInventoryResponse()
    }
}
