package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.inventory.InternalGetCommittedInventoryLevelsRequestValidator
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * Serves the committed units catalogs holds, for callers that compute an inventory adjustment against them.
 *
 * Takes no brand or product token and performs no ownership check: committed units are not brand-private to
 * a `@BackendAccess` caller, and requiring one would mean either trusting a token the caller supplies or
 * paying for an ownership lookup that changes no answer.
 *
 * `@BackendAccess` only, matching [InternalResetOnHandInventoryLevelsAction]. Add `@ShopIntegrationAccess`
 * when a shop-integration caller exists, not before.
 *
 * [Priority.LOW] rather than [Priority.CRITICAL]: the reconciliation callers this serves resume where they
 * left off, so shedding this under load costs a retry rather than a user-visible failure.
 */
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
@Singleton
internal class InternalGetCommittedInventoryLevelsAction @Inject internal constructor(
    private val localInventoryServiceClient: LocalInventoryServiceClient,
    private val requestValidator: InternalGetCommittedInventoryLevelsRequestValidator,
) : WebAction,
    CatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer {

    @EndpointPriority(priority = Priority.LOW)
    @BackendAccess
    @LogRequest
    override fun InternalGetCommittedInventoryLevels(
        request: InternalGetCommittedInventoryLevelsRequest,
    ): InternalGetCommittedInventoryLevelsResponse {
        val productOptionTokens = requestValidator.validateRequestMetadata(request)

        val brandLocationTokens = localInventoryServiceClient.getBrandLocationTokens(productOptionTokens)
        val locationCommittedUnits = localInventoryServiceClient.getLocationCommittedUnits(productOptionTokens)

        return InternalGetCommittedInventoryLevelsResponse(
            committedUnitsByProductOptionToken = locationCommittedUnits
                .filterKeys { it in brandLocationTokens }
                .values
                .flatMap { it.entries }
                .associate { (productOptionToken, quantity) -> productOptionToken.id to quantity.toProto() },
            locationCommittedUnits = locationCommittedUnits.flatMap { (inventoryLocationToken, committedUnitsByOption) ->
                committedUnitsByOption.map { (productOptionToken, quantity) ->
                    InternalGetCommittedInventoryLevelsResponse.LocationCommittedUnits(
                        productOptionToken = productOptionToken.id,
                        inventoryLocationToken = inventoryLocationToken.id,
                        committedUnits = quantity.toProto(),
                    )
                }
            },
        )
    }
}
