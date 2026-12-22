package com.faire.product.api

import com.faire.brand.reviews.BrandReviewService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductVisibilityChecker
import com.faire.proto.data.GetProductBrandReviewsSummaryResponse
import com.faire.ratelimit.BackendTeapotEndpointRateLimitingService
import com.faire.settings.AntiAbuseSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductBrandReviewsSummaryApi @Inject constructor(
    private val brandReviewService: BrandReviewService,
    private val backendTeapotEndpointRateLimitingService: BackendTeapotEndpointRateLimitingService,
    private val productVisibilityChecker: ProductVisibilityChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : ProductBrandReviewsSummaryApi {
    override fun getReviewsSummaryForProductAndBrand(
        productToken: Token<PRODUCT>,
    ): GetProductBrandReviewsSummaryResponse {
        if (ProductReviewTeapotRateLimiting.isEnabled(sessionDataProvider, settings)) {
            backendTeapotEndpointRateLimitingService.maybeRateLimitAuthenticatedEndpoint(
                rateLimitConfigurations = settings.get(
                    AntiAbuseSetting.PRODUCT_BRAND_REVIEWS_SUMMARY_TEAPOT_RATE_LIMITING_CONFIG,
                ),
            )
        }

        productVisibilityChecker.checkProductVisibleToCurrentSession(productToken)

        return brandReviewService.getBrandReviewsSummaryForProductAndBrand(
            productToken = productToken,
        )
    }
}
