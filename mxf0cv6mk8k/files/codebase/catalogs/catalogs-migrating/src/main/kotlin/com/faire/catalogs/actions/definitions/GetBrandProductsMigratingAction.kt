package com.faire.catalogs.actions.definitions

import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse

/**
 * Searches a brand's products.
 *
 * Implemented by the catalogs `GetBrandProductsAction`. Callers inject
 * `CatalogsServiceMigratingBulkProductEditorApisClient`, which calls catalogs over RPC from the monolith and
 * in-process within catalogs.
 */
interface GetBrandProductsMigratingAction : CatalogsMigratingBulkProductEditorAction {
    fun getBrandProducts(request: GetBrandProductsRequest): GetBrandProductsResponse
}
