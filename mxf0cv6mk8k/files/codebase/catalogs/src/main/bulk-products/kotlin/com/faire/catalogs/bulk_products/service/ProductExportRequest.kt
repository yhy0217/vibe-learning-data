package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.xlsx.columns.BulkImportTemplateType

sealed class ProductExportRequest(
    val productTokens: List<Token<PRODUCT>>?,
    val productFilters: BrandProductsFilterRequest?,
    val includeUnpublished: Boolean = true,
    val bulkImportTemplateType: BulkImportTemplateType = BulkImportTemplateType.DEFAULT,
    val productOptionsTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>? = null,
)

class SpecifiedProductsExport(productTokens: List<Token<PRODUCT>>) : ProductExportRequest(productTokens, null)

class FilteredProductExport(
    productFilters: BrandProductsFilterRequest,
) : ProductExportRequest(
    productTokens = null,
    productFilters = productFilters,
)

object AllProductExport : ProductExportRequest(null, null)

// for export requests from bulk uploader page
object DefaultProductExport : ProductExportRequest(null, null, false)

/**
 * Class representing a product export request for weights and dimensions.
 */
class WeightsAndDimsProductExport(
    productOptionsTokens: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>,
) : ProductExportRequest(
    productTokens = productOptionsTokens.keys.toList(),
    productFilters = null,
    bulkImportTemplateType = BulkImportTemplateType.WEIGHTS_AND_DIMS_COLLECTION,
    productOptionsTokensByProductToken = productOptionsTokens,
)
