package com.faire.shipments.service

import com.faire.common.normalizeToAscii

private val SWISS_MWST_VAT_PATTERN = Regex("CHE[0-9]{9}MWST")

/**
 * Normalizes tax identifiers sent to EasyPost (tax_identifiers on shipments): ASCII normalization,
 * then keeps only letters and digits (spaces and punctuation removed) so VAT/EORI values match carrier expectations.
 *
 * Name and company lines for DHL use [EasyPostDhlAddressSanitizer] (strip non-alphanumerics and truncate only).
 */
internal object EasyPostTaxIdNormalizer {
    fun normalizeSwissVat(raw: String?, countryAlpha2: String): String? {
        if (countryAlpha2 != "CH") {
            return raw
        }
        val normalized = normalizeForEasyPostTaxIdentifier(raw)
        return if (normalized != null && SWISS_MWST_VAT_PATTERN.matches(normalized)) {
            normalized.removeSuffix("MWST")
        } else {
            raw
        }
    }

    fun normalizeForEasyPostTaxIdentifier(raw: String?): String? {
        if (raw == null) {
            return null
        }
        val ascii = raw.normalizeToAscii()
        val lettersAndDigitsOnly = ascii.filter { it.isLetterOrDigit() }
        return lettersAndDigitsOnly.ifEmpty { null }
    }
}
