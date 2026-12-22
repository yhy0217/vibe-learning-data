package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.bulk_products.service.AllProductExport
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.DefaultProductExport
import com.faire.catalogs.bulk_products.service.FilteredProductExport
import com.faire.catalogs.bulk_products.service.ProductExportRequest
import com.faire.catalogs.bulk_products.service.SpecifiedProductsExport
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.product.filters_extensions.BrandProductFiltersValidator
import com.faire.proto.data.BulkProductExportRequest.ExportType
import com.faire.proto.data.BulkProductExportRequest.ExportType.ALL_PRODUCTS
import com.faire.proto.data.BulkProductExportRequest.ExportType.DEFAULT_BULK_EXPORT_PRODUCTS
import com.faire.proto.data.BulkProductExportRequest.ExportType.FILTERED_PRODUCTS
import com.faire.proto.data.BulkProductExportRequest.ExportType.SELECTED_PRODUCTS
import com.faire.proto.product.BrandProductsFilterRequest

/**
 * Resolves a [com.faire.proto.data.BulkProductExportRequest]'s wire fields into the internal
 * [ProductExportRequest] shape used by [BrandBulkProductService.exportProducts].
 *
 * Does not handle [com.faire.proto.data.BulkProductExportRequest.ExportType.WEIGHTS_AND_DIMS_COLLECTION]:
 * that export type is resolved via a DB-backed service call and is handled by the caller before
 * reaching this resolver.
 */
internal object BulkProductExportRequestResolver {
    fun resolve(
        exportType: ExportType?,
        productTokens: List<Token<PRODUCT>>,
        productFilters: BrandProductsFilterRequest?,
    ): ProductExportRequest {
        return when (exportType) {
            DEFAULT_BULK_EXPORT_PRODUCTS -> DefaultProductExport
            ALL_PRODUCTS -> AllProductExport
            SELECTED_PRODUCTS -> SpecifiedProductsExport(productTokens = productTokens)
            FILTERED_PRODUCTS -> resolveFilteredProductExport(productFilters)
            else -> if (productTokens.isNotEmpty()) SpecifiedProductsExport(productTokens = productTokens) else DefaultProductExport
        }
    }

    private fun resolveFilteredProductExport(productFilters: BrandProductsFilterRequest?): FilteredProductExport {
        val filters = productFilters ?: throw badRequest("No filter provided")
        val validationResult = BrandProductFiltersValidator.validate(filters.brandProductFilters)
        if (!validationResult.valid) {
            throw badRequest(validationResult.validationFailureMessage)
        }
        return FilteredProductExport(productFilters = filters)
    }
}
