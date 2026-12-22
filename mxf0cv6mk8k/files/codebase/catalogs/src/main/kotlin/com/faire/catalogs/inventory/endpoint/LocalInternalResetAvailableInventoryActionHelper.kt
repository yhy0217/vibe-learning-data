package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.inventory.internal.service.InternalInventoryService
import com.faire.catalogs.products.inventory.InternalResetAvailableInventoryLevelsRequestValidator
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implements the `updateInventoryLevels` flow between `catalogs` and `backend`.
 *
 * Request-shape validation is delegated to
 * [InternalResetAvailableInventoryLevelsRequestValidator], which is shared with catalogs fake
 * inventory clients to keep fake behavior aligned with real endpoint semantics.
 */
@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class LocalInternalResetAvailableInventoryActionHelper @Inject constructor(
    private val internalInventoryService: InternalInventoryService,
    private val requestValidator: InternalResetAvailableInventoryLevelsRequestValidator,
) {
    fun resetAvailableInventoryLevels(
        request: InternalResetAvailableInventoryLevelsRequest,
    ): InternalResetAvailableInventoryLevelsResponse {
        val validatedRequest = requestValidator.validateRequestMetadata(request)

        internalInventoryService.updateInventoryLevels(
            brandToken = validatedRequest.brandToken,
            validatedInventoryUpdates = validatedRequest.inventoryUpdates,
            changeSource = validatedRequest.changeSource,
        )

        return InternalResetAvailableInventoryLevelsResponse()
    }
}
