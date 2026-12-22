package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.OpenCycleCooldownCalculator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val OPENED_AT = DateTime.parse("2026-09-15T12:00:00.000Z")

private val OPEN_CYCLE_BLOCK_DAYS_BY_PROGRAM = mapOf(
    WSP_ENFORCEMENT to 14,
    MSRP_ENFORCEMENT to 14,
    AMAZON_ENFORCEMENT to 14,
    OVERPRICE_REMEDIATION to 30,
    UNDERPRICE_REMEDIATION to 30,
)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class OpenCycleCooldownCalculatorTest {
    @ParameterizedTest
    @EnumSource(PricingProgram::class)
    fun `blockExpiresAt uses 14 days for enforcement and 30 days otherwise`(program: PricingProgram) {
        val expectedDays = OPEN_CYCLE_BLOCK_DAYS_BY_PROGRAM.getValue(program)

        assertThat(OpenCycleCooldownCalculator.blockExpiresAt(program, OPENED_AT))
            .isEqualTo(OPENED_AT.plusDays(expectedDays))
    }
}
