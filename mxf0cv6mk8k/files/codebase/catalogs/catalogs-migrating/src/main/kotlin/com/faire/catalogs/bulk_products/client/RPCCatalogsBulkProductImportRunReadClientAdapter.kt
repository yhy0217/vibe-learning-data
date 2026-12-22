package com.faire.catalogs.bulk_products.client

import com.faire.catalogs.proto.bulk_products.CatalogsBulkProductImportRunReadApiRPCServiceClient
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeRequest
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeResponse
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensRequest
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensResponse
import com.faire.core.http.safeExecute
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RPCCatalogsBulkProductImportRunReadClientAdapter @Inject internal constructor(
    private val rpcClient: CatalogsBulkProductImportRunReadApiRPCServiceClient,
) : CatalogsBulkProductImportRunReadClient {
    override fun getImportRunsByTokens(request: GetImportRunsByTokensRequest): GetImportRunsByTokensResponse {
        return rpcClient.GetImportRunsByTokens().safeExecute(request) { _, e -> throw e }
    }

    override fun existsImportRunForBrandAndLinesheetType(
        request: ExistsImportRunForBrandAndLinesheetTypeRequest,
    ): ExistsImportRunForBrandAndLinesheetTypeResponse {
        return rpcClient.ExistsImportRunForBrandAndLinesheetType().safeExecute(request) { _, e -> throw e }
    }
}
