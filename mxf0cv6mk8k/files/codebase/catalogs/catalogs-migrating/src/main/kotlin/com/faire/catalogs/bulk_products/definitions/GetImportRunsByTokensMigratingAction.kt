package com.faire.catalogs.bulk_products.definitions

import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensRequest
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensResponse

interface GetImportRunsByTokensMigratingAction {
    /**
     * For replicated runs, the overview and logs can lag the run status by seconds.
     * Callers needing a complete summary should request the overview and treat a `COMPLETE` run
     * without one as not yet complete.
     */
    fun getImportRunsByTokens(request: GetImportRunsByTokensRequest): GetImportRunsByTokensResponse
}
