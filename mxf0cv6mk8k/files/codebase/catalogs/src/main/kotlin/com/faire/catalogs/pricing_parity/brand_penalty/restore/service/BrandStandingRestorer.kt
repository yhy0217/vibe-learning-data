package com.faire.catalogs.pricing_parity.brand_penalty.restore.service

import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.brands.proto.RemoveBrandPenaltyRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PENALTY
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.http.executeCatching
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandStandingRestorer @Inject constructor(
    private val outstandingViolationCheckers: Set<@JvmSuppressWildcards OutstandingViolationChecker>,
    private val brandPenaltyClient: BrandPenaltyRPCServiceClient,
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun restore(brandToken: Token<BRAND>, removedBy: Token<USER>, reason: String): BrandStandingRestoreResult {
        check(!transactor.inTransaction()) { "Can't call the brands service from a transaction" }
        val removedPenaltyTokens = findInEffectPenaltyTokens(brandToken)
        if (removedPenaltyTokens.isEmpty()) {
            return BrandStandingRestoreResult.NothingToRestore
        }
        val outstanding = outstandingViolationCheckers.flatMap { it.findOutstanding(brandToken) }
        if (outstanding.isNotEmpty()) {
            return BrandStandingRestoreResult.Refused(outstanding)
        }

        for (penaltyToken in removedPenaltyTokens) {
            brandPenaltyClient.RemovePenalty().executeCatching(
                RemoveBrandPenaltyRequest(
                    penaltyToken = penaltyToken.id,
                    removedBy = removedBy.id,
                    removalReason = reason,
                ),
            ).getOrThrow()
        }
        logger.info(
            "brand_standing_restored",
            mapOf(
                "brandToken" to brandToken.id,
                "removedBy" to removedBy.id,
                "removedPenaltyTokens" to removedPenaltyTokens.joinToString(",") { it.id },
            ),
        )
        return BrandStandingRestoreResult.Restored(removedPenaltyTokens)
    }

    private fun findInEffectPenaltyTokens(brandToken: Token<BRAND>): List<Token<BRAND_PENALTY>> {
        val now = clock.currentTimeMillis()
        return brandPenaltyClient.GetPenaltyHistory()
            .executeCatching(GetPenaltyHistoryRequest(brandToken = brandToken.id))
            .getOrThrow()
            .penalties
            .filter { it.isInEffectAt(now) }
            .map { penalty ->
                requireNotNull(penalty.token) { "Brands returned an in-effect penalty without a token" }
                    .toToken<BRAND_PENALTY>()
            }
    }

    private fun BrandPenalty.isInEffectAt(now: Long): Boolean {
        val startsAt = requireNotNull(startsAt) { "Brands returned penalty $token without startsAt" }
        val hasStarted = startsAt <= now
        val hasEnded = endsAt?.let { it <= now } ?: false
        return removedAt == null && hasStarted && !hasEnded
    }
}

internal sealed interface BrandStandingRestoreResult {
    data class Refused(val outstanding: List<OutstandingViolation>) : BrandStandingRestoreResult

    data class Restored(val removedPenaltyTokens: List<Token<BRAND_PENALTY>>) : BrandStandingRestoreResult

    data object NothingToRestore : BrandStandingRestoreResult
}
