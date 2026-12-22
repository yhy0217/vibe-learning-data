package com.faire.catalogs.actions.definitions

import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse

/**
 * This action is used to update product tax profiles.
 */
interface UpdateProductTaxProfileMigratingAction : CatalogsMigratingBulkProductEditorAction {
    fun updateProductTaxProfile(
        request: UpdateProductTaxProfileRequest,
    ): UpdateProductTaxProfileResponse
}
