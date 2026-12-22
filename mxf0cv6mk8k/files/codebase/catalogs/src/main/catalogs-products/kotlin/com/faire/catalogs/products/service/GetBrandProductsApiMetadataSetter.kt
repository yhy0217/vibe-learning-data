package com.faire.catalogs.products.service

import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.proto.product.GetBrandProductsRequest.RequestSource
import com.faire.scope.ActionLoggingMetadata
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Request metadata setter for [GetBrandProductsApiHelper].
 */
@Singleton
internal class GetBrandProductsApiMetadataSetter @Inject constructor(
    private val actionLoggingMetadataProvider: ActionScoped<ActionLoggingMetadata>,
) {
    private val actionLoggingMetadata: ActionLoggingMetadata?
        get() = actionLoggingMetadataProvider.getIfInScope()

    fun setMetadata(brandCatalogSize: Long, requestSource: RequestSource) {
        actionLoggingMetadata?.putIfAbsent("faire.brand.catalog_size", brandCatalogSize)
        actionLoggingMetadata?.putIfAbsent("faire.brand_products.request_source", requestSource.name)
    }
}
