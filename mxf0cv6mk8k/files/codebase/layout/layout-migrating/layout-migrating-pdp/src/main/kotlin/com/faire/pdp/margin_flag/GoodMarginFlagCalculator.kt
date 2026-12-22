package com.faire.pdp.margin_flag

import com.faire.proto.data.FaireMoney
import java.math.BigDecimal
import java.math.RoundingMode

private const val MARGIN_SCALE = 6
private val FLAG_THRESHOLD = BigDecimal("0.05")

/**
 * The selected option's comparison margin and its category median, both as fractions, for an option that clears
 * the flag threshold.
 */
internal data class GoodMarginFlagEvaluation(
    val optionMargin: BigDecimal,
    val categoryMedianMargin: BigDecimal,
)

/**
 * Applies the good margin flag rule: the comparison margin, `(MSRP - discounted WSP) / MSRP`, must be at least the
 * category median plus 5 percentage points. Margins are computed in decimal so a margin exactly on the threshold
 * flags. A price pair that is incomplete, in two currencies, or has no positive MSRP never flags.
 */
internal object GoodMarginFlagCalculator {
    fun evaluate(msrp: FaireMoney?, discountedWsp: FaireMoney?, peerMedianPct: Double): GoodMarginFlagEvaluation? {
        val optionMargin = comparisonMargin(msrp, discountedWsp) ?: return null
        val categoryMedianMargin = BigDecimal.valueOf(peerMedianPct)
        if (optionMargin < categoryMedianMargin + FLAG_THRESHOLD) {
            return null
        }
        return GoodMarginFlagEvaluation(optionMargin = optionMargin, categoryMedianMargin = categoryMedianMargin)
    }

    private fun comparisonMargin(msrp: FaireMoney?, discountedWsp: FaireMoney?): BigDecimal? {
        if (msrp == null || discountedWsp == null || msrp.currency != discountedWsp.currency) {
            return null
        }
        val msrpCents = msrp.amountCents ?: return null
        val discountedWspCents = discountedWsp.amountCents ?: return null
        if (msrpCents <= 0) {
            return null
        }
        return BigDecimal.valueOf(msrpCents - discountedWspCents)
            .divide(BigDecimal.valueOf(msrpCents), MARGIN_SCALE, RoundingMode.HALF_UP)
    }
}
