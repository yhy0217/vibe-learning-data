package com.faire.catalogs.actions.definitions

import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse

/**
 * Updates a single product.
 */
interface UpdateBrandProductMigratingAction : CatalogsMigratingBulkProductEditorAction {
    fun updateBrandProductUpdate(request: UpdateBrandProductRequest): UpdateBrandProductResponse
}
