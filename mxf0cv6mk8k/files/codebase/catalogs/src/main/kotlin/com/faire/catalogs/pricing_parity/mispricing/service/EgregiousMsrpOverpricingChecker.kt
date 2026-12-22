package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Determines whether a Faire retail price constitutes an egregious overpricing relative to a
 * reference MSRP. A retail price at or above 1.5x the reference MSRP is considered egregious.
 *
 * The threshold is inclusive to match the data science targeting policy that stamps `is_egregious`
 * on ingested rows (`observed_price_diff >= 0.50`); a row sitting exactly at 1.5x must resolve the
 * same way regardless of whether it arrived via ingestion or via MSRP review writeback.
 *
 * A non-positive retail price is never egregious. When [referenceMsrpCents] is zero, any positive
 * retail price is flagged as egregious, since there is no baseline to justify the overpricing.
 *
 * Currency matching is the caller's responsibility; this checker operates purely on cents.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object EgregiousMsrpOverpricingChecker {

    fun isFaireRetailPriceEgregious(faireRetailPriceCents: Long, referenceMsrpCents: Long): Boolean {
        return faireRetailPriceCents > 0L && faireRetailPriceCents >= referenceMsrpCents * EGREGIOUS_MULTIPLIER
    }

    private const val EGREGIOUS_MULTIPLIER = 1.5
}
