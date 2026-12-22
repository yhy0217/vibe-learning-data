package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.brands.proto.BrandPenaltyType
import com.faire.brands.proto.GetActivePenaltiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.http.executeCatching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GET_ACTIVE_PENALTIES_BATCH_SIZE = 1000

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewDownrankedBrandFetcher @Inject internal constructor(
    private val brandPenaltyRPCServiceClient: BrandPenaltyRPCServiceClient,
) {
    fun findDownrankedBrands(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return brandTokens.chunked(GET_ACTIVE_PENALTIES_BATCH_SIZE).flatMapTo(mutableSetOf()) { batch ->
            brandPenaltyRPCServiceClient.GetActivePenalties()
                .executeCatching(GetActivePenaltiesRequest(brandTokens = batch.map { it.id }))
                .getOrThrow()
                .penalties
                .filter { it.penaltyType == BrandPenaltyType.SEARCH_DOWNRANK }
                .map { it.brandToken!!.toToken<BRAND>() }
        }
    }
}
