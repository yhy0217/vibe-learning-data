package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.persistence.Id
import org.joda.time.DateTime

internal data class ExistingDownrankSignalSnapshot(
    val id: Id<DbPricingDownrankProductSignal>,
    val version: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val signal: PricingDownrankSignal,
    val score: Long,
    val firstFlaggedAt: DateTime,
)

internal data class DownrankSignalUpsert(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val signal: PricingDownrankSignal,
    val score: Long,
    val firstFlaggedAt: DateTime,
)

internal data class DownrankSignalDrop(
    val id: Id<DbPricingDownrankProductSignal>,
    val version: Long,
    val productToken: Token<PRODUCT>,
    val signal: PricingDownrankSignal,
)

/**
 * Side-effect-free reconciliation plan computed from current catalogs per-signal state and
 * evaluated [PricingDownrankSignalSource]s. Exposes combined scores and delta counts for SHADOW
 * diffs and bad-run guards before [PricingDownrankSyncService.applyPlan] mutates state.
 */
class PricingDownrankSyncPlan internal constructor(
    val evaluatedAt: DateTime,
    val brandTokens: Set<Token<BRAND>>?,
    val evaluatedSignals: Set<PricingDownrankSignal>,
    val activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
    val liftedProductTokens: Set<Token<PRODUCT>>,
    val addedProductTokens: Set<Token<PRODUCT>>,
    val previousActiveProductCount: Int,
    val activeProductCountBySignal: Map<PricingDownrankSignal, Int>,
    internal val upserts: List<DownrankSignalUpsert>,
    internal val drops: List<DownrankSignalDrop>,
) {
    val hasDynamoWrites: Boolean
        get() = activeScoresByProductToken.isNotEmpty() || liftedProductTokens.isNotEmpty()
}

internal object PricingDownrankSyncPlanner {
    fun plan(
        existingRows: List<ExistingDownrankSignalSnapshot>,
        incomingBySignal: Map<PricingDownrankSignal, List<PricingDownrankSignalCandidate>>,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): PricingDownrankSyncPlan {
        require(incomingBySignal.isNotEmpty()) {
            "At least one PricingDownrankSignalSource must be evaluated"
        }

        val evaluatedSignals = incomingBySignal.keys.toSet()
        if (brandTokens != null && brandTokens.isEmpty()) {
            return PricingDownrankSyncPlan(
                evaluatedAt = now,
                brandTokens = brandTokens,
                evaluatedSignals = evaluatedSignals,
                activeScoresByProductToken = mapOf(),
                liftedProductTokens = setOf(),
                addedProductTokens = setOf(),
                previousActiveProductCount = 0,
                activeProductCountBySignal = evaluatedSignals.associateWith { 0 },
                upserts = listOf(),
                drops = listOf(),
            )
        }

        require(brandTokens == null || existingRows.all { it.brandToken in brandTokens }) {
            "Existing downrank signals must be within the requested brand scope"
        }

        val deduplicatedIncoming = incomingBySignal.mapValues { (signal, candidates) ->
            deduplicateAndValidateCandidates(
                signal = signal,
                candidates = candidates,
                brandTokens = brandTokens,
            )
        }

        val existingByKey = existingRows.associateBy { it.productToken to it.signal }
        val previousActiveProducts = existingRows.mapToSet { it.productToken }

        val upserts = mutableListOf<DownrankSignalUpsert>()
        val targetScoresByProduct = mutableMapOf<Token<PRODUCT>, Long>()
        val activeCountBySignal = mutableMapOf<PricingDownrankSignal, Int>()

        for (existing in existingRows) {
            if (existing.signal !in evaluatedSignals) {
                targetScoresByProduct.mergeMaxScore(existing.productToken, existing.score)
                activeCountBySignal[existing.signal] = (activeCountBySignal[existing.signal] ?: 0) + 1
            }
        }

        val incomingKeys = mutableSetOf<Pair<Token<PRODUCT>, PricingDownrankSignal>>()
        for ((signal, candidatesByProduct) in deduplicatedIncoming) {
            activeCountBySignal[signal] = candidatesByProduct.size
            for ((productToken, candidate) in candidatesByProduct) {
                val key = productToken to signal
                incomingKeys += key
                targetScoresByProduct.mergeMaxScore(productToken, candidate.score)

                val existing = existingByKey[key]
                if (existing == null) {
                    upserts += DownrankSignalUpsert(
                        productToken = productToken,
                        brandToken = candidate.brandToken,
                        signal = signal,
                        score = candidate.score,
                        firstFlaggedAt = now,
                    )
                } else if (existing.score != candidate.score || existing.brandToken != candidate.brandToken) {
                    upserts += DownrankSignalUpsert(
                        productToken = productToken,
                        brandToken = candidate.brandToken,
                        signal = signal,
                        score = candidate.score,
                        firstFlaggedAt = existing.firstFlaggedAt,
                    )
                }
            }
        }

        val drops = existingRows
            .filter { it.signal in evaluatedSignals && (it.productToken to it.signal) !in incomingKeys }
            .map { existing ->
                DownrankSignalDrop(
                    id = existing.id,
                    version = existing.version,
                    productToken = existing.productToken,
                    signal = existing.signal,
                )
            }

        val activeProducts = targetScoresByProduct.keys
        val liftedProductTokens = previousActiveProducts - activeProducts
        val addedProductTokens = activeProducts - previousActiveProducts

        return PricingDownrankSyncPlan(
            evaluatedAt = now,
            brandTokens = brandTokens,
            evaluatedSignals = evaluatedSignals,
            activeScoresByProductToken = targetScoresByProduct.toMap(),
            liftedProductTokens = liftedProductTokens,
            addedProductTokens = addedProductTokens,
            previousActiveProductCount = previousActiveProducts.size,
            activeProductCountBySignal = activeCountBySignal.toMap(),
            upserts = upserts,
            drops = drops,
        )
    }

    private fun deduplicateAndValidateCandidates(
        signal: PricingDownrankSignal,
        candidates: List<PricingDownrankSignalCandidate>,
        brandTokens: Set<Token<BRAND>>?,
    ): Map<Token<PRODUCT>, PricingDownrankSignalCandidate> {
        val byProduct = mutableMapOf<Token<PRODUCT>, PricingDownrankSignalCandidate>()
        for (candidate in candidates) {
            PricingDownrankScores.validateActiveScore(signal, candidate.score)
            if (brandTokens != null) {
                require(candidate.brandToken in brandTokens) {
                    "Candidate brand ${candidate.brandToken} for product ${candidate.productToken} is outside requested scope"
                }
            }
            val existing = byProduct[candidate.productToken]
            if (existing == null) {
                byProduct[candidate.productToken] = candidate
            } else {
                require(existing.brandToken == candidate.brandToken) {
                    "Conflicting brand tokens for product ${candidate.productToken} in signal ${signal.id}: " +
                        "${existing.brandToken} vs ${candidate.brandToken}"
                }
                if (candidate.score > existing.score) {
                    byProduct[candidate.productToken] = candidate
                }
            }
        }
        return byProduct
    }

    private fun MutableMap<Token<PRODUCT>, Long>.mergeMaxScore(
        productToken: Token<PRODUCT>,
        score: Long,
    ) {
        val current = this[productToken]
        if (current == null || score > current) {
            this[productToken] = score
        }
    }
}
