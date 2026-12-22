package com.faire.catalogs.products.endpoint

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_PRODUCT_SELECTION_EXPORT_261217
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.proto.product.ProductSelection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Lists the products in a [ProductSelection], reading only their tokens from the search index, for Export.
 */
@Singleton
class SelectedProductTokensResolver @Inject internal constructor(
    private val getBrandProductsApiHelper: GetBrandProductsApiHelper,
    private val brandProductsSearchService: BrandProductsSearchService,
    private val settings: Settings,
) {
    fun getSelectedProductTokens(request: GetSelectedProductTokensRequest): GetSelectedProductTokensResponse {
        val brandToken = getBrandProductsApiHelper.resolveBrandToken(request.brandToken)
        val selection = requireRequestNotNull(request.selection) { "selection is required" }
        return GetSelectedProductTokensResponse(
            productTokens = getSelectedProductTokens(brandToken, selection).map { it.id },
        )
    }

    fun getSelectedProductTokens(brandToken: Token<BRAND>, selection: ProductSelection): List<Token<PRODUCT>> {
        if (!settings.get(brandToken, ENABLE_PRODUCT_SELECTION_EXPORT_261217)) {
            throw forbidden("Exporting a product selection is turned off")
        }
        val productFilters = InternalProductFilters(
            selection = getBrandProductsApiHelper.buildInternalProductSelection(selection),
        )
        val productTokens = linkedSetOf<Token<PRODUCT>>()
        var searchAfter: List<FieldValue>? = listOf()
        while (searchAfter != null) {
            val page = brandProductsSearchService.getProductTokensAfter(
                GetProductsAfterRequest(
                    brandToken = brandToken,
                    pageSize = PAGE_SIZE,
                    sortBy = SortBy.A_TO_Z,
                    productFilters = productFilters,
                    overrideLocaleKey = null,
                    searchAfter = searchAfter,
                ),
            )
            productTokens += page.productTokens
            requireRequest(productTokens.size <= MAX_SELECTED_PRODUCTS) {
                "selection must not have more than $MAX_SELECTED_PRODUCTS products"
            }
            searchAfter = page.nextSearchAfter
        }
        return productTokens.toList()
    }

    companion object {
        const val MAX_SELECTED_PRODUCTS = 10_000
        private const val PAGE_SIZE = 1_000
    }
}
