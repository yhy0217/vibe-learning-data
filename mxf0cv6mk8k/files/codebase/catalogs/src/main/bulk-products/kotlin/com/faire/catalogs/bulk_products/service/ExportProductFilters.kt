package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductsFilterRequest

/**
 * WARNING: ExportProductFilters is used in ExportCatalogChunkJob
 */
internal data class ExportProductFilters(
    val brandToken: Token<BRAND>,
    val currentTimeInMillis: Long,
    val productTokens: List<Token<PRODUCT>>? = null,
    val productFilters: BrandProductsFilterRequest? = null,
    // below parameters nullable for backwards compatibility
    val includeUnpublished: Boolean? = true,
    val productState: Product.LifecycleState? = null,
    val productOptionTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>? = null,
)
