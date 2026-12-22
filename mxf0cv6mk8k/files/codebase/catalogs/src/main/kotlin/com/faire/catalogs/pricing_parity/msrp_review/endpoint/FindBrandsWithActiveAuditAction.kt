package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewAuditStatusService
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.pricing_parity.msrp_review.FindBrandsWithActiveAuditRequest
import com.faire.proto.pricing_parity.msrp_review.FindBrandsWithActiveAuditResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewRPCServiceFindBrandsWithActiveAuditBlockingServer
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/** Hard cap on brand tokens per [FindBrandsWithActiveAuditAction] request; over-cap returns gRPC `INVALID_ARGUMENT`. */
private const val MAX_BRAND_TOKENS_PER_REQUEST: Int = 500

/** Returns the subset of [FindBrandsWithActiveAuditRequest.brandTokens] with a non-terminal MSRP review audit. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class FindBrandsWithActiveAuditAction @Inject internal constructor(
    private val msrpReviewAuditStatusService: MsrpReviewAuditStatusService,
) : WebAction, MsrpReviewRPCServiceFindBrandsWithActiveAuditBlockingServer {

    @BackendAccess
    @LogRequest
    override fun FindBrandsWithActiveAudit(
        request: FindBrandsWithActiveAuditRequest,
    ): FindBrandsWithActiveAuditResponse {
        requireRequest(request.brandTokens.size <= MAX_BRAND_TOKENS_PER_REQUEST) {
            "Too many brand tokens in request: ${request.brandTokens.size} > $MAX_BRAND_TOKENS_PER_REQUEST"
        }

        if (request.brandTokens.isEmpty()) {
            return FindBrandsWithActiveAuditResponse()
        }

        val requestedBrandTokens = request.brandTokens.mapToSet { it.toValidatedToken<BRAND>() }
        val activeAuditBrands = msrpReviewAuditStatusService.findBrandsWithActiveAudit(requestedBrandTokens)

        return FindBrandsWithActiveAuditResponse(
            activeAuditBrands = activeAuditBrands.map { it.id },
        )
    }
}
