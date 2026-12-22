package com.faire.shipments.service

private val ALPHA_NUMERIC_REGEX = "[^a-zA-Z0-9]".toRegex()

fun String.isEqualToCarrier(matchingCarrier: String): Boolean {
    return this.isEqualToTerm(matchingCarrier)
}

fun String.isEqualToCarrierService(matchingService: String): Boolean {
    return this.isEqualToTerm(matchingService)
}

private fun String.isEqualToTerm(matchingTerm: String): Boolean {
    return this.replace(ALPHA_NUMERIC_REGEX, "").lowercase() ==
        matchingTerm.replace(ALPHA_NUMERIC_REGEX, "").lowercase()
}
