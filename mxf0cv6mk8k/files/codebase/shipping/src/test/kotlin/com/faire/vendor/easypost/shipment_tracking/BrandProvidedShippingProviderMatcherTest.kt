package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.ABF_FREIGHT
import com.faire.shipments.ShipmentCarrier.CANADA_POST
import com.faire.shipments.ShipmentCarrier.FEDEX
import com.faire.shipments.ShipmentCarrier.GSO
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.vendor.easypost.shipment_tracking.metrics.InferredProviderFuzzyMatchResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

@TagProductArea(ProductArea.SHIPPING)
internal class BrandProvidedShippingProviderMatcherTest {
    @ParameterizedTest(name = "brandProvided={0}, inferred={1}, expectedMatch={2}")
    @MethodSource("inferredCarrierMatchCases")
    fun `matches inferred carrier fuzzily`(
        brandProvidedShippingProviderName: String,
        inferredCarrier: ShipmentCarrier,
        expectedMatch: Boolean,
    ) {
        assertThat(
            BrandProvidedShippingProviderMatcher.matchesInferredCarrier(
                brandProvidedShippingProviderName = brandProvidedShippingProviderName,
                inferredCarrier = inferredCarrier,
            ),
        ).isEqualTo(expectedMatch)
    }

    @Test
    fun `evaluateInferredProviderUpdate always updates when fuzzy match setting is disabled`() {
        val decision = BrandProvidedShippingProviderMatcher.evaluateInferredProviderUpdate(
            enableFuzzyBrandProvidedShippingProviderMatch = false,
            brandProvidedShippingProviderName = "GLS",
            inferredCarrier = CANADA_POST,
        )

        assertThat(decision.shouldUpdate).isTrue()
        assertThat(decision.fuzzyMatchResult).isNull()
    }

    @Test
    fun `evaluateInferredProviderUpdate records fuzzy match result when setting is enabled`() {
        val matchingDecision = BrandProvidedShippingProviderMatcher.evaluateInferredProviderUpdate(
            enableFuzzyBrandProvidedShippingProviderMatch = true,
            brandProvidedShippingProviderName = "Fedx",
            inferredCarrier = FEDEX,
        )
        val nonMatchingDecision = BrandProvidedShippingProviderMatcher.evaluateInferredProviderUpdate(
            enableFuzzyBrandProvidedShippingProviderMatch = true,
            brandProvidedShippingProviderName = "GLS",
            inferredCarrier = CANADA_POST,
        )

        assertThat(matchingDecision.shouldUpdate).isTrue()
        assertThat(matchingDecision.fuzzyMatchResult).isEqualTo(InferredProviderFuzzyMatchResult.MATCH)
        assertThat(nonMatchingDecision.shouldUpdate).isFalse()
        assertThat(nonMatchingDecision.fuzzyMatchResult).isEqualTo(InferredProviderFuzzyMatchResult.NO_MATCH)
    }

    companion object {
        @JvmStatic
        fun inferredCarrierMatchCases(): Stream<Arguments> {
            return Stream.of(
                Arguments.of("Fedx", FEDEX, true),
                Arguments.of("Fedx Ground", FEDEX, true),
                Arguments.of("USPS", UPS, true),
                Arguments.of("UPS Ground", UPS, true),
                Arguments.of("GLS", CANADA_POST, false),
                Arguments.of("R + L Freight", CANADA_POST, false),
                Arguments.of("GLS", GSO, true),
                Arguments.of("FedEx", FEDEX, true),
                Arguments.of("Canada Post", CANADA_POST, true),
                Arguments.of("ABF", ABF_FREIGHT, true),
                Arguments.of("ABF Freight", ABF_FREIGHT, true),
            )
        }
    }
}
