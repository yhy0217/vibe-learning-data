package com.faire.catalogs.products.inventory.fake

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.products.getProductOptions
import com.faire.catalogs.products.inventory.InternalResetOnHandInventoryLevelsRequestValidator
import com.faire.catalogs.products.inventory.commitInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
/**
 * Fixture-backed fake RPC handler for InternalResetOnHandInventoryLevels. Shares
 * [InternalResetOnHandInventoryLevelsRequestValidator] with the real catalogs action.
 *
 * Reproduces what tests assert on: the whole batch is resolved before any write, a nonexistent option and a
 * batch spanning brands are both rejected as bad requests, and a replayed idempotence token is a no-op. The
 * owning brand is derived from the options rather than asserted by the caller, as on the real path.
 *
 * It does not reproduce transactional atomicity, since the real path commits in chunks. It also creates
 * inventory state on first write rather than requiring it to be seeded, and scopes tokens to this RPC where
 * the real cache is shared with `resetInventoryUnits`.
 */
internal class FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
@Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val requestValidator: InternalResetOnHandInventoryLevelsRequestValidator,
) : CatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer {
    private val appliedIdempotenceTokens = mutableSetOf<String>()

    override fun InternalResetOnHandInventoryLevels(
        request: InternalResetOnHandInventoryLevelsRequest,
    ): InternalResetOnHandInventoryLevelsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsInventoryRPCServiceClient::InternalResetOnHandInventoryLevels,
            request,
        )

        // Before the idempotence check, as on the real path: a malformed replay is still a bad request.
        val validatedRequest = requestValidator.validateRequestMetadata(request)

        if (validatedRequest.idempotenceToken in appliedIdempotenceTokens) {
            return InternalResetOnHandInventoryLevelsResponse()
        }

        val productOptions = serviceEventFixture.getProductOptions(validatedRequest.optionTokens)

        // Eager `map`, so the whole batch is resolved before any write below.
        val resolvedQuantities = validatedRequest.quantities.map { quantity ->
            val optionToken = quantity.productOptionToken
            val productOption = productOptions[optionToken]
                ?: throw badRequest("No product option exists for ${optionToken.id}")

            productOption to quantity
        }

        // The brand is derived from the options rather than asserted by the caller, matching the real path.
        val brands = resolvedQuantities.mapToSet { (productOption, _) -> productOption.brandToken }
        requireRequest(brands.size == 1) {
            "All product options must belong to the same brand"
        }

        for ((productOption, quantity) in resolvedQuantities) {
            val optionToken = quantity.productOptionToken

            val onHandQuantity = quantity.onHandQuantity
            if (onHandQuantity != null) {
                serviceEventFixture.resetOnHandInventory(
                    brandToken = productOption.brandToken,
                    productToken = productOption.productToken,
                    productOptionToken = optionToken,
                    onHandQuantity = onHandQuantity,
                )
            }

            val committedQuantity = quantity.committedQuantity
            if (committedQuantity != null) {
                serviceEventFixture.commitInventory(
                    brandToken = productOption.brandToken,
                    productToken = productOption.productToken,
                    optionToken = optionToken,
                    quantity = committedQuantity,
                )
            }
        }

        // After the writes, as on the real path, so a call that threw can be retried.
        appliedIdempotenceTokens += validatedRequest.idempotenceToken

        return InternalResetOnHandInventoryLevelsResponse()
    }
}
