@file:TagProductArea(ProductArea.INTERNAL_API_INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.product.toValidatedProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared request-shape validator for InternalResetOnHandInventoryLevels.
 *
 * Mirrors [InternalResetAvailableInventoryLevelsRequestValidator]: it is used by both the real catalogs
 * action and catalogs-owned fake clients so request validation stays in one place and fake behavior
 * remains high-fidelity.
 *
 * Note that this validator only checks request shape. It does not resolve the owning brand or check that the
 * options agree on one; that is an authorization concern owned by the write path.
 */
@Singleton
class InternalResetOnHandInventoryLevelsRequestValidator @Inject constructor() {
    /**
     * Validates and normalizes request data used by both real and fake on-hand inventory reset handlers.
     *
     * The returned [ValidatedRequestMetadata.quantities] list contains typed tokens and decoded quantities
     * so downstream handlers do not need to re-parse proto fields.
     */
    fun validateRequestMetadata(
        request: InternalResetOnHandInventoryLevelsRequest,
    ): ValidatedRequestMetadata {
        val idempotenceToken = requireRequestNotNullOrBlank(request.idempotenceToken) { "idempotenceToken" }

        // Not a no-op: the brand is derived from the options, so an empty batch has no brand to resolve
        // against and would otherwise 200 having opened a write transaction and burnt its idempotence token.
        requireRequestNotNullOrEmpty(request.inventoryUpdates) { "inventoryUpdates must not be empty" }

        // Required before dedup below, which would otherwise report a missing token as a phantom duplicate.
        val parsedOptionTokens = request.inventoryUpdates.map { inventoryUpdate ->
            requireRequestNotNull(inventoryUpdate.productOptionToken?.toValidatedToken<PRODUCT_OPTION>()) {
                "productOptionToken must be provided"
            }
        }

        val optionTokens = parsedOptionTokens.toSet()

        if (optionTokens.size != request.inventoryUpdates.size) {
            val duplicates = request.inventoryUpdates.groupBy { it.productOptionToken }
                .filter { it.value.size > 1 }
                .map { it.key }
            throw badRequest("Duplicate requests for productOptionToken: ${duplicates.joinToString()}")
        }

        val quantities = request.inventoryUpdates
            .zip(parsedOptionTokens)
            .map { (inventoryUpdate, productOptionToken) ->
                val onHandQuantity = inventoryUpdate.onHand?.toData()

                val committedQuantity = inventoryUpdate.committed?.toData()
                requireRequest(committedQuantity == null || committedQuantity is InventoryQuantity.Quantity) {
                    "inventoryUpdates[${productOptionToken.id}].committed must be a " +
                        "[InventoryQuantity.Quantity] if present"
                }

                InventoryServiceClient.OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = onHandQuantity,
                    committedQuantity = committedQuantity,
                )
            }

        val changeSource = request.changeSource?.toValidatedProductCreationSource()

        return ValidatedRequestMetadata(
            idempotenceToken = idempotenceToken,
            optionTokens = optionTokens,
            quantities = quantities,
            changeSource = changeSource,
        )
    }

    data class ValidatedRequestMetadata(
        val idempotenceToken: String,
        val optionTokens: Set<Token<PRODUCT_OPTION>>,
        val quantities: List<InventoryServiceClient.OptionQuantity>,
        val changeSource: ProductCreationSource?,
    )
}
