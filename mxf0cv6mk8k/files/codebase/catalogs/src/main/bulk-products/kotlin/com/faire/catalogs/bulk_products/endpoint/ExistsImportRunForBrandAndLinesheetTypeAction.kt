package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.bulk_products.definitions.ExistsImportRunForBrandAndLinesheetTypeMigratingAction
import com.faire.catalogs.bulk_products.service.BulkProductImportRunReader
import com.faire.catalogs.proto.bulk_products.CatalogsBulkProductImportRunReadApiRPCServiceExistsImportRunForBrandAndLinesheetTypeBlockingServer
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeRequest
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeResponse
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.misk.authentication.BackendAccess
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(BULK_PRODUCT_UPLOAD)
internal class ExistsImportRunForBrandAndLinesheetTypeAction @Inject constructor(
    private val reader: BulkProductImportRunReader,
) : WebAction,
    ExistsImportRunForBrandAndLinesheetTypeMigratingAction,
    CatalogsBulkProductImportRunReadApiRPCServiceExistsImportRunForBrandAndLinesheetTypeBlockingServer {
    @BackendAccess
    @DoNotLogRequest
    @EnableInputValidation
    override fun ExistsImportRunForBrandAndLinesheetType(
        request: ExistsImportRunForBrandAndLinesheetTypeRequest,
    ): ExistsImportRunForBrandAndLinesheetTypeResponse {
        return existsImportRunForBrandAndLinesheetType(request)
    }

    @DoNotLogRequest
    override fun existsImportRunForBrandAndLinesheetType(
        request: ExistsImportRunForBrandAndLinesheetTypeRequest,
    ): ExistsImportRunForBrandAndLinesheetTypeResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "Brand token is required" }.toValidatedToken<BRAND>()
        val linesheetType = requireRequestNotNull(request.linesheetType) { "Linesheet type is required" }
        return ExistsImportRunForBrandAndLinesheetTypeResponse(
            exists = reader.existsImportRunForBrandAndLinesheetType(brandToken, linesheetType),
        )
    }
}
