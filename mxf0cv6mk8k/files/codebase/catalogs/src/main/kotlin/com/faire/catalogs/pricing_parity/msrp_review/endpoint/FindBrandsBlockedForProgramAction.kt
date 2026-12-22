package com.faire.catalogs.pricing_parity.msrp_review.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.toPricingProgram
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.pricing_parity.msrp_review.FindBrandsBlockedForProgramRequest
import com.faire.proto.pricing_parity.msrp_review.FindBrandsBlockedForProgramResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewRPCServiceFindBrandsBlockedForProgramBlockingServer
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

private const val MAX_BRAND_TOKENS_PER_REQUEST: Int = 500

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class FindBrandsBlockedForProgramAction @Inject internal constructor(
    private val brandPricingIssueCooldownService: BrandPricingIssueCooldownService,
) : WebAction, MsrpReviewRPCServiceFindBrandsBlockedForProgramBlockingServer {

    @BackendAccess
    @LogRequest
    override fun FindBrandsBlockedForProgram(
        request: FindBrandsBlockedForProgramRequest,
    ): FindBrandsBlockedForProgramResponse {
        requireRequest(request.brandTokens.size <= MAX_BRAND_TOKENS_PER_REQUEST) {
            "Too many brand tokens in request: ${request.brandTokens.size} > $MAX_BRAND_TOKENS_PER_REQUEST"
        }
        val program = requireRequestNotNull(request.program?.toPricingProgram()) { "A pricing program is required" }

        val blockedBrands = brandPricingIssueCooldownService.findBrandsBlockedFor(
            program = program,
            brandTokens = request.brandTokens.mapToSet { it.toValidatedToken<BRAND>() },
        )

        return FindBrandsBlockedForProgramResponse(
            blockedBrands = blockedBrands.map { it.id },
        )
    }
}
