@file:TagProductArea(ProductArea.INTERNAL_API_INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
 * Shared request-shape validator for InternalResetAvailableInventoryLevels.
 *
 * This validator is used by both real catalogs action code and catalogs-owned fake clients so
 * request validation stays in one place and fake behavior remains high-fidelity. The fake client
 * remains lightweight and in-memory, so services can use it in fast tests without re-implementing
 * request validation logic.
 */
@Singleton
class InternalResetAvailableInventoryLevelsRequestValidator @Inject constructor() {
    /**
     * Validates and normalizes request data used by both real and fake inventory reset handlers.
     *
     * The returned [ValidatedRequestMetadata.inventoryUpdates] list contains typed tokens and
     * decoded quantities so downstream handlers do not need to re-parse proto fields.
     */
    fun validateRequestMetadata(
        request: InternalResetAvailableInventoryLevelsRequest,
    ): ValidatedRequestMetadata {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken must be provided"
        }

        val parsedOptionTokens = request.inventoryUpdates.map {
            it.productOptionToken?.toValidatedToken<PRODUCT_OPTION>()
        }

        val optionTokens = parsedOptionTokens.filterNotNull().toSet()

        if (optionTokens.size != request.inventoryUpdates.size) {
            val duplicates = request.inventoryUpdates.groupBy { it.productOptionToken }
                .filter { it.value.size > 1 }
                .map { it.key }
            throw badRequest("Duplicate requests for productOptionToken: ${duplicates.joinToString()}")
        }

        val validatedInventoryUpdates = request.inventoryUpdates
            .zip(parsedOptionTokens)
            .map { (inventoryUpdate, parsedOptionToken) ->
                val productOptionToken = requireRequestNotNull(parsedOptionToken) {
                    "productOptionToken must be provided"
                }

                val availableQuantity = requireRequestNotNull(inventoryUpdate.availableQuantity?.toData()) {
                    "availableQuantity must be provided"
                }

                ValidatedInventoryUpdate(
                    productOptionToken = productOptionToken,
                    availableQuantity = availableQuantity,
                )
            }

        val changeSource = request.changeSource?.toValidatedProductCreationSource()

        return ValidatedRequestMetadata(
            brandToken = brandToken,
            optionTokens = optionTokens,
            inventoryUpdates = validatedInventoryUpdates,
            changeSource = changeSource,
        )
    }

    data class ValidatedRequestMetadata(
        val brandToken: Token<BRAND>,
        val optionTokens: Set<Token<PRODUCT_OPTION>>,
        val inventoryUpdates: List<ValidatedInventoryUpdate>,
        val changeSource: ProductCreationSource?,
    )

    data class ValidatedInventoryUpdate(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val availableQuantity: InventoryQuantity,
    )
}
