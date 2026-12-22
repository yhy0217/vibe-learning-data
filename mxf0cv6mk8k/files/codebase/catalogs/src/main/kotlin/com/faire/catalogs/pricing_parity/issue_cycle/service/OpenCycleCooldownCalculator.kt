package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private const val ENFORCEMENT_OPEN_CYCLE_BLOCK_DAYS = 14
private const val REMEDIATION_OPEN_CYCLE_BLOCK_DAYS = 30

@TagProductArea(ProductArea.PRICING_PARITY)
internal object OpenCycleCooldownCalculator {
    fun blockExpiresAt(program: PricingProgram, openedAt: DateTime): DateTime {
        val days = if (program.isEnforcement()) {
            ENFORCEMENT_OPEN_CYCLE_BLOCK_DAYS
        } else {
            REMEDIATION_OPEN_CYCLE_BLOCK_DAYS
        }
        return openedAt.plusDays(days)
    }
}
