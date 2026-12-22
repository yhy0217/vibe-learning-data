package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import org.joda.time.DateTime

/**
 * Single product flagged by a [PricingDownrankSignalSource]. [score] is bounded to
 * `1..99` to match Search's `maxDownrankScore = 99` (`100` excludes products from search).
 */
data class PricingDownrankSignalCandidate(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val score: Long,
) {
    init {
        PricingDownrankScores.validateActiveScore(score)
    }
}

/**
 * Pluggable source of product-level pricing-parity downrank signals.
 *
 * Each implementation owns one [signal] and returns the complete set of products currently
 * flagged by that signal in scope (`brandTokens == null` for all brands, or a specific brand
 * subset for per-brand recomputes).
 */
interface PricingDownrankSignalSource {
    val signal: PricingDownrankSignal

    fun fetchFlaggedProducts(
        session: ReadSession,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): List<PricingDownrankSignalCandidate>
}
