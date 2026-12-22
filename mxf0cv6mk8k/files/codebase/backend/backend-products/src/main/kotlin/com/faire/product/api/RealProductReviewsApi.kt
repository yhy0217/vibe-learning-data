package com.faire.product.api

import com.faire.brand.reviews.BrandReviewService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductVisibilityChecker
import com.faire.proto.data.BrandReviewsSortBy
import com.faire.proto.data.GetBrandReviewsResponse
import com.faire.proto.data.SortOrder
import com.faire.ratelimit.BackendTeapotEndpointRateLimitingService
import com.faire.settings.AntiAbuseSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductReviewsApi @Inject constructor(
    private val brandReviewService: BrandReviewService,
    private val backendTeapotEndpointRateLimitingService: BackendTeapotEndpointRateLimitingService,
    private val productVisibilityChecker: ProductVisibilityChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : ProductReviewsApi {
    override fun getBrandReviewsForProduct(
        productToken: Token<PRODUCT>,
        requestedSortOrder: SortOrder?,
        requestedSortBy: BrandReviewsSortBy?,
        requestedPage: Int?,
        requestedPageSize: Int?,
        requestedRating: Int?,
        viewAsRetailer: Boolean?,
    ): GetBrandReviewsResponse {
        if (ProductReviewTeapotRateLimiting.isEnabled(sessionDataProvider, settings)) {
            backendTeapotEndpointRateLimitingService.maybeRateLimitAuthenticatedEndpoint(
                rateLimitConfigurations = settings.get(AntiAbuseSetting.PRODUCT_REVIEW_TEAPOT_RATE_LIMITING_CONFIG),
            )
        }

        productVisibilityChecker.checkProductVisibleToCurrentSession(productToken)

        return brandReviewService.getBrandReviewsForProduct(
            productToken = productToken,
            requestedSortOrder = requestedSortOrder,
            requestedSortBy = requestedSortBy,
            requestedPage = requestedPage,
            requestedPageSize = requestedPageSize,
            requestedRating = requestedRating,
            viewAsRetailer = viewAsRetailer,
        )
    }
}
