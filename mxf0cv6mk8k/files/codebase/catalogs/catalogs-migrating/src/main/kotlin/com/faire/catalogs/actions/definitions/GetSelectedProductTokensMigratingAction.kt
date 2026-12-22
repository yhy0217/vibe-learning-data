package com.faire.catalogs.actions.definitions

import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse

/**
 * Lists the products in a brand's product selection, as tokens only.
 *
 * Implemented by the catalogs `GetSelectedProductTokensAction`. Callers inject
 * `CatalogsServiceMigratingBulkProductEditorApisClient`, which calls catalogs over RPC from the monolith and
 * in-process within catalogs.
 */
interface GetSelectedProductTokensMigratingAction : CatalogsMigratingBulkProductEditorAction {
    fun getSelectedProductTokens(request: GetSelectedProductTokensRequest): GetSelectedProductTokensResponse
}
