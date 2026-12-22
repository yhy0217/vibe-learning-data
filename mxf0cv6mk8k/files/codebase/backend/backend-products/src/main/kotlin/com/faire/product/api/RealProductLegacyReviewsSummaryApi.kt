package com.faire.product.api

import com.faire.brand.reviews.BrandReviewService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductVisibilityChecker
import com.faire.proto.data.GetPublicBrandReviewsSummaryResponse
import com.faire.ratelimit.BackendTeapotEndpointRateLimitingService
import com.faire.settings.AntiAbuseSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductLegacyReviewsSummaryApi @Inject constructor(
    private val brandReviewService: BrandReviewService,
    private val backendTeapotEndpointRateLimitingService: BackendTeapotEndpointRateLimitingService,
    private val productVisibilityChecker: ProductVisibilityChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : ProductLegacyReviewsSummaryApi {
    override fun getBrandReviewsSummaryForProduct(
        productToken: Token<PRODUCT>,
    ): GetPublicBrandReviewsSummaryResponse {
        if (ProductReviewTeapotRateLimiting.isEnabled(sessionDataProvider, settings)) {
            backendTeapotEndpointRateLimitingService.maybeRateLimitAuthenticatedEndpoint(
                rateLimitConfigurations = settings.get(AntiAbuseSetting.PRODUCT_REVIEW_SUMMARY_TEAPOT_RATE_LIMITING_CONFIG),
            )
        }

        productVisibilityChecker.checkProductVisibleToCurrentSession(productToken)

        return brandReviewService.getBrandReviewsSummaryForProduct(
            productToken = productToken,
        )
    }
}
