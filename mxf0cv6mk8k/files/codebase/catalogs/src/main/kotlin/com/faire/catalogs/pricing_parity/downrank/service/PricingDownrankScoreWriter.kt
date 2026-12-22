package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import org.joda.time.DateTime

/** Outcome of writing combined product downrank scores to the derived sink. */
data class PricingDownrankWriteResult(
    val failedProductTokens: Set<Token<PRODUCT>> = setOf(),
    val cause: Throwable? = null,
) {
    val hasFailures: Boolean
        get() = failedProductTokens.isNotEmpty()
}

/**
 * Derived product-level downrank score sink (backed by `{env}.shared.pricing_downrank_products`).
 *
 * Reasons and brand attribution stay exclusively in catalogs persistence. Implementations receive
 * only combined per-product scores (`1..99` for active downranks with 2-day TTL, and lifted
 * products written with `downranking_score = 0` and ~7-day TTL).
 */
interface PricingDownrankScoreWriter {
    fun write(
        activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
        liftedProductTokens: Set<Token<PRODUCT>>,
        now: DateTime,
    ): PricingDownrankWriteResult
}
