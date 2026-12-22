@file:TagProductArea(ProductArea.INTERNAL_API_INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class InternalGetInventoryLocationsRequestValidator @Inject constructor() {
    fun validateRequestMetadata(request: InternalGetInventoryLocationsRequest): Token<BRAND> {
        requireRequest(request.managedBy != InventoryLocation.ManagedBy.MANAGED_BY_UNKNOWN) {
            "managedBy must not be ${InventoryLocation.ManagedBy.MANAGED_BY_UNKNOWN}"
        }
        return request.brandToken.toValidatedRequiredToken()
    }
}
