package com.faire.catalogs.products.inventory.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.products.getProductOptions
import com.faire.catalogs.products.inventory.InternalResetAvailableInventoryLevelsRequestValidator
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
/**
 * Fixture-backed fake RPC handler for InternalResetAvailableInventoryLevels.
 *
 * Request-shape validation is delegated to
 * [InternalResetAvailableInventoryLevelsRequestValidator], shared with the real catalogs action
 * helper and other inventory fakes to keep behavior consistent across test modes.
 */
internal class FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
@Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val requestValidator: InternalResetAvailableInventoryLevelsRequestValidator,
) : CatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer {
    override fun InternalResetAvailableInventoryLevels(
        request: InternalResetAvailableInventoryLevelsRequest,
    ): InternalResetAvailableInventoryLevelsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsInventoryRPCServiceClient::InternalResetAvailableInventoryLevels,
            request,
        )

        val validatedRequest = requestValidator.validateRequestMetadata(request)
        val brandToken = validatedRequest.brandToken
        val optionTokens = validatedRequest.optionTokens

        val productOptions = serviceEventFixture.getProductOptions(optionTokens)

        for (inventoryUpdate in validatedRequest.inventoryUpdates) {
            val optionToken = inventoryUpdate.productOptionToken
            val productOption = productOptions[optionToken]
                ?: throw notFound(message = "Product option $optionToken not found in product options")

            if (productOption.brandToken != brandToken) {
                throw notFound(optionToken.id)
            }

            val availableQuantity = inventoryUpdate.availableQuantity

            InternalInventoryHelper.resetAvailableInventory(
                serviceEventFixture = serviceEventFixture,
                productOption = productOption,
                availableQuantity = availableQuantity,
            )
        }

        return InternalResetAvailableInventoryLevelsResponse()
    }
}
