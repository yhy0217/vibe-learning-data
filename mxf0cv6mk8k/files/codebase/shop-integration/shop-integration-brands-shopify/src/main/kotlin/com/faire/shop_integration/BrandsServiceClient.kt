package com.faire.shop_integration

import com.faire.brands.proto.BrandsRPCServiceOnboardingMigratingApisServiceClient
import com.faire.brands.proto.GetBrandInboundApplicationInfoRequest
import com.faire.brands.proto.GetBrandInboundApplicationInfoResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.http.safeExecute
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_HOME)

/**
 * gRPC-backed client for the brands service.
 *
 * Each method returns a shop-integration domain type directly, with errors producing a
 * gracefully degraded result rather than propagating exceptions.
 */
@Singleton
internal class BrandsServiceClient @Inject constructor(
    private val brandsRpcClient: BrandsRPCServiceOnboardingMigratingApisServiceClient,
) {
    fun getBrandInboundApplicationInfo(
        brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION>,
    ): BrandInboundApplicationInfo {
        val response = brandsRpcClient.GetBrandInboundApplicationInfo()
            .safeExecute(
                request = GetBrandInboundApplicationInfoRequest(
                    brandInboundApplicationToken = brandInboundApplicationToken.id,
                ),
            ) { _, throwable ->
                logger.error(
                    throwable = throwable,
                    message = "Failed to obtain brand inbound application info for inbound application with token " +
                        "$brandInboundApplicationToken",
                )
                GetBrandInboundApplicationInfoResponse(
                    status = GetBrandInboundApplicationInfoResponse.Status.STATUS_UNKNOWN,
                )
            }
        return toApplicationInfo(response)
    }

    private fun toApplicationInfo(
        response: GetBrandInboundApplicationInfoResponse,
    ): BrandInboundApplicationInfo {
        val status = when (response.status) {
            GetBrandInboundApplicationInfoResponse.Status.STATUS_UNKNOWN ->
                BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN
            GetBrandInboundApplicationInfoResponse.Status.APPROVED -> BrandInboundApplicationStatus.APPROVED
            GetBrandInboundApplicationInfoResponse.Status.WAITLISTED -> BrandInboundApplicationStatus.WAITLISTED
            GetBrandInboundApplicationInfoResponse.Status.REJECTED -> BrandInboundApplicationStatus.REJECTED
            null -> BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN
        }
        return BrandInboundApplicationInfo(
            brandInboundApplicationStatus = status,
            brandInboundApplicationWaitlistedReason = response.waitlistedReason,
            brandApplicationName = response.brandName,
        )
    }
}
