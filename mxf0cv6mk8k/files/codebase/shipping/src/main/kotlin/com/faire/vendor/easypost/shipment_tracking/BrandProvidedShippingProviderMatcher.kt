package com.faire.vendor.easypost.shipment_tracking

import com.faire.common.matchesFuzzily
import com.faire.shipments.ShipmentCarrier
import com.faire.vendor.easypost.shipment_tracking.metrics.InferredProviderFuzzyMatchResult

/**
 * Decides whether an EasyPost-inferred carrier plausibly matches the brand's free-form
 * [brandProvidedShippingProviderName] on a ship-on-your-own shipment.
 *
 * [ShipmentCarrier] is carrier-only (e.g. FedEx), but brands often type carrier plus service
 * (e.g. "UPS Ground"). Matching compares progressively longer word prefixes from the brand
 * input against known name variants for the inferred carrier, allowing up to one typo per
 * comparison.
 *
 * Examples:
 * - "Fedx Ground" vs FedEx → match (prefix "Fedx")
 * - "GLS" vs Canada Post → no match
 */
internal object BrandProvidedShippingProviderMatcher {
    private const val MAX_CARRIER_NAME_EDIT_DISTANCE = 1

    fun evaluateInferredProviderUpdate(
        enableFuzzyBrandProvidedShippingProviderMatch: Boolean,
        brandProvidedShippingProviderName: String?,
        inferredCarrier: ShipmentCarrier?,
    ): InferredProviderUpdateDecision {
        if (!enableFuzzyBrandProvidedShippingProviderMatch) {
            return InferredProviderUpdateDecision(shouldUpdate = true, fuzzyMatchResult = null)
        }
        if (brandProvidedShippingProviderName.isNullOrBlank() || inferredCarrier == null) {
            return InferredProviderUpdateDecision(shouldUpdate = true, fuzzyMatchResult = null)
        }
        val matches = matchesInferredCarrier(brandProvidedShippingProviderName, inferredCarrier)
        return InferredProviderUpdateDecision(
            shouldUpdate = matches,
            fuzzyMatchResult = if (matches) {
                InferredProviderFuzzyMatchResult.MATCH
            } else {
                InferredProviderFuzzyMatchResult.NO_MATCH
            },
        )
    }

    fun matchesInferredCarrier(
        brandProvidedShippingProviderName: String,
        inferredCarrier: ShipmentCarrier,
    ): Boolean {
        val inferredCarrierNames = inferredCarrierNameVariants(inferredCarrier)
        return leadingWordPrefixes(brandProvidedShippingProviderName).any { brandPrefix ->
            inferredCarrierNames.any { inferredName ->
                namesFuzzyMatch(brandPrefix, inferredName)
            }
        }
    }

    /**
     * Builds carrier-level prefixes from free-form brand input.
     *
     * "UPS Ground" becomes ["UPS", "UPS Ground"] so a service suffix does not prevent matching
     * on the carrier token alone.
     */
    private fun leadingWordPrefixes(brandProvidedName: String): List<String> {
        val words = brandProvidedName.trim().split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) {
            return listOf(brandProvidedName)
        }
        return (1..words.size).map { prefixLength ->
            words.take(prefixLength).joinToString(" ")
        }
    }

    private fun inferredCarrierNameVariants(carrier: ShipmentCarrier): List<String> {
        return listOf(
            carrier.displayName,
            carrier.easyPostName,
            carrier.name,
            carrier.toClientString(),
        ).plus(carrier.legacyEasyPostNames).distinct()
    }

    private fun namesFuzzyMatch(brandName: String, inferredCarrierName: String): Boolean {
        return brandName.matchesFuzzily(
            other = inferredCarrierName,
            maxEditDistance = MAX_CARRIER_NAME_EDIT_DISTANCE,
        ).isMatch ||
            inferredCarrierName.matchesFuzzily(
                other = brandName,
                maxEditDistance = MAX_CARRIER_NAME_EDIT_DISTANCE,
            ).isMatch
    }
}

internal data class InferredProviderUpdateDecision(
    val shouldUpdate: Boolean,
    val fuzzyMatchResult: InferredProviderFuzzyMatchResult?,
)
