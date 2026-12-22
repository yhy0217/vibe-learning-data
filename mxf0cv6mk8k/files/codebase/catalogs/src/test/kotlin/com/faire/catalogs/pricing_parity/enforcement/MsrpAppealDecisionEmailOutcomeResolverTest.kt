package com.faire.catalogs.pricing_parity.enforcement

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailOutcomeResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailOutcomeResolver.Outcome
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDecisionEmailOutcomeResolverTest {

    @ParameterizedTest
    @MethodSource("outcomes")
    fun `resolves email outcome from issue statuses`(
        issueStatuses: List<ProductUniverseProductOptionPriceStatus>,
        expected: Outcome,
    ) {
        assertThat(MsrpAppealDecisionEmailOutcomeResolver.resolve(issueStatuses)).isEqualTo(expected)
    }

    @Test
    fun `empty issue list sends no email`() {
        assertThat(MsrpAppealDecisionEmailOutcomeResolver.resolve(listOf())).isEqualTo(Outcome.NONE)
    }

    companion object {
        @JvmStatic
        fun outcomes(): List<Arguments> = listOf(
            Arguments.of(listOf(PENDING), Outcome.REJECTION),
            Arguments.of(listOf(PENDING, REJECTED), Outcome.REJECTION),
            Arguments.of(listOf(PENDING, RESOLVED), Outcome.REJECTION),
            Arguments.of(listOf(RESOLVED), Outcome.NONE),
            Arguments.of(listOf(INVALID), Outcome.NONE),
            Arguments.of(listOf(RESOLVED, INVALID), Outcome.NONE),
            Arguments.of(listOf(REJECTED), Outcome.APPROVAL),
            Arguments.of(listOf(REJECTED, RESOLVED), Outcome.APPROVAL),
            Arguments.of(listOf(REJECTED, INVALID), Outcome.APPROVAL),
            Arguments.of(listOf(APPEALED), Outcome.NONE),
        )
    }
}
