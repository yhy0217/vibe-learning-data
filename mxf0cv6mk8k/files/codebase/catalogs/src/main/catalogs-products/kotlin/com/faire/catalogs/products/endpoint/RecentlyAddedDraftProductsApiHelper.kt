package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountResponse
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Helper class for recently added draft products API actions.
 */
@Singleton
internal class RecentlyAddedDraftProductsApiHelper @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductsSearchService: BrandProductsSearchService,
) {
    /**
     * Returns recently added draft products.
     */
    fun getProducts(
        request: GetBrandRecentlyAddedDraftProductsRequest,
    ): GetBrandRecentlyAddedDraftProductsResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken
            ?: throw ApiException.unauthorized()

        val pageNumber = request.paginationData?.pageNumber ?: GetBrandProductsApiHelper.DEFAULT_PRODUCT_PAGE_NUMBER
        val pageSize = request.paginationData?.pageSize ?: GetBrandProductsApiHelper.DEFAULT_PRODUCT_PAGE_SIZE
        val recentDays = request.recentDays ?: BrandProductsSearchService.DEFAULT_RECENT_DAYS

        val productsResult = brandProductsSearchService.getRecentlyAddedDraftProducts(
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
            recentDays = recentDays,
        )

        val pageCount = (productsResult.totalResults + pageSize - 1) / pageSize

        val nextRequest = if (pageNumber < pageCount) {
            request.copy(paginationData = RequestPaginationData(pageNumber + 1, pageSize))
        } else {
            null
        }

        // products are sorted by product's created time in ascending order
        return GetBrandRecentlyAddedDraftProductsResponse(
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = productsResult.totalResults,
            ),
            nextRequest = nextRequest,
            products = productsResult.products,
        )
    }

    /**
     * Returns recently added draft products count.
     */
    fun getProductCount(
        request: GetBrandRecentlyAddedDraftProductsCountRequest,
    ): GetBrandRecentlyAddedDraftProductsCountResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken
            ?: throw ApiException.unauthorized()
        val recentDays = request.recentDays ?: BrandProductsSearchService.DEFAULT_RECENT_DAYS

        val draftProductCountAndLatestCreatedAt = brandProductsSearchService
            .getRecentlyAddedDraftProductCountAndLatestCreatedAt(brandToken = brandToken, recentDays = recentDays)

        return GetBrandRecentlyAddedDraftProductsCountResponse(
            count = draftProductCountAndLatestCreatedAt?.totalCount ?: 0,
            latestCreatedAt = draftProductCountAndLatestCreatedAt?.latestCreatedAt?.let { DateTime(it).millis },
        )
    }
}
