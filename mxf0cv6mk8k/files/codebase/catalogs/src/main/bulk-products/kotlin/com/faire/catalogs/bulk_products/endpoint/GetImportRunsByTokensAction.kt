package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.catalogs.bulk_products.definitions.GetImportRunsByTokensMigratingAction
import com.faire.catalogs.bulk_products.service.BulkProductImportRunReader
import com.faire.catalogs.proto.bulk_products.CatalogsBulkProductImportRunReadApiRPCServiceGetImportRunsByTokensBlockingServer
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensRequest
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensResponse
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.mapToSet
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.misk.authentication.BackendAccess
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

private const val MAX_RUN_TOKENS = 100

@Singleton
@TagProductArea(BULK_PRODUCT_UPLOAD)
internal class GetImportRunsByTokensAction @Inject constructor(
    private val reader: BulkProductImportRunReader,
) : WebAction,
    GetImportRunsByTokensMigratingAction,
    CatalogsBulkProductImportRunReadApiRPCServiceGetImportRunsByTokensBlockingServer {
    @BackendAccess
    @DoNotLogRequest
    @EnableInputValidation
    override fun GetImportRunsByTokens(request: GetImportRunsByTokensRequest): GetImportRunsByTokensResponse {
        return getImportRunsByTokens(request)
    }

    @DoNotLogRequest
    override fun getImportRunsByTokens(request: GetImportRunsByTokensRequest): GetImportRunsByTokensResponse {
        requireRequest(request.runTokens.size <= MAX_RUN_TOKENS) { "At most $MAX_RUN_TOKENS run tokens per request" }
        return reader.getImportRunsByTokens(
            runTokens = request.runTokens.mapToSet { it.toValidatedToken<BULK_PRODUCT_IMPORT_RUN>() },
            includeOverview = request.includeOverview == true,
            includeLogSummary = request.includeLogSummary == true,
        )
    }
}
