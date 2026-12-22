package com.faire.shipments.service

/**
 * DHL Express limits company and recipient name fields; non-alphanumeric characters (except spaces)
 * are removed and the result is truncated. Used when building [com.faire.proto.easypost.EasyPostAddress].
 *
 * This is strip-and-truncate only (no ASCII transliteration). Tax IDs use [EasyPostTaxIdNormalizer],
 * which applies ASCII normalization before stripping non-alphanumerics.
 */
internal object EasyPostDhlAddressSanitizer {
    const val NAME_LENGTH_CAP: Int = 32

    fun sanitizeLine(line: String?): String? {
        return line?.filter { it.isLetterOrDigit() || it == ' ' }?.take(NAME_LENGTH_CAP)
    }
}
