package com.faire.catalogs.persistence.pricing_parity.downrank.entities

private val SIGNAL_ID_PATTERN = Regex("^[A-Z][A-Z0-9_]{0,99}$")

/**
 * Shared score bounds for product-level pricing-parity downranking. Search's
 * `maxDownrankScore` is `99` (`100` excludes products from search results), `0` lifts a downrank,
 * and egregious MSRP uses a fixed score of `99` with no graded severity.
 */
object PricingDownrankScores {
    const val LIFTED_SCORE: Long = 0L
    const val MIN_ACTIVE_SCORE: Long = 1L
    const val MAX_ACTIVE_SCORE: Long = 99L
    const val EGREGIOUS_MSRP_SCORE: Long = 99L

    fun validateActiveScore(score: Long) {
        require(score in MIN_ACTIVE_SCORE..MAX_ACTIVE_SCORE) {
            "Active downrank score must be between $MIN_ACTIVE_SCORE and $MAX_ACTIVE_SCORE. Was $score"
        }
    }

    fun validateActiveScore(
        signal: PricingDownrankSignal,
        score: Long,
    ) {
        validateActiveScore(score)
        if (signal == PricingDownrankSignal.EGREGIOUS_MSRP) {
            require(score == EGREGIOUS_MSRP_SCORE) {
                "Egregious MSRP downrank score must be $EGREGIOUS_MSRP_SCORE. Was $score"
            }
        }
    }
}

/**
 * Identifier for a pricing-parity product-level downrank signal stored exclusively in catalogs
 * persistence. Kept string-backed so new signals can plug in without rolling-deploy enum breaks.
 */
data class PricingDownrankSignal(val id: String) {
    init {
        require(SIGNAL_ID_PATTERN.matches(id)) {
            "Invalid downrank signal id: $id"
        }
    }

    companion object {
        val EGREGIOUS_MSRP = PricingDownrankSignal("EGREGIOUS_MSRP")
    }
}
