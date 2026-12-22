package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.Page
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.GetAllBrandProductTagsResponse
import com.faire.proto.data.PaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides common API level functionality for get all brand product tags
 */
@Singleton
internal class GetAllBrandProductTagsApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductTagManager: BrandProductTagManager,
) {
    fun getAllBrandProductTags(
        brandToken: Token<BRAND>,
        query: String?,
        page: Int?,
        pageSize: Int?,
        excludeProduct: Token<PRODUCT>?,
    ): GetAllBrandProductTagsResponse {
        val session = sessionDataProvider.getOrThrow()
        if (brandToken != session.brandOrEditAsBrandToken) {
            throw SessionData.sessionException()
        }

        val effectivePage = page ?: 1
        val effectivePageSize = pageSize ?: 10

        val result = brandProductTagManager.getAllBrandProductTags(
            brandToken = brandToken,
            query = query,
            page = effectivePage,
            pageSize = effectivePageSize,
            excludeProduct = excludeProduct,
        )

        return GetAllBrandProductTagsResponse(
            brandProductTags = result.results,
            paginationData = PaginationData(
                pageNumber = effectivePage.toLong(),
                pageSize = effectivePageSize.toLong(),
                pageCount = Page.calculatePageCount(result.totalCount, effectivePageSize.toLong()),
                totalResults = result.totalCount,
            ),
        )
    }
}
