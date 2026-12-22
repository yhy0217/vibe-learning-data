package com.faire.catalogs.actions.definitions

import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse

/**
 * This action is used to clear product tax profiles.
 */
interface ClearProductTaxProfileMigratingAction : CatalogsMigratingBulkProductEditorAction {
    fun clearProductTaxProfile(
        request: ClearProductTaxProfileRequest,
    ): ClearProductTaxProfileResponse
}
