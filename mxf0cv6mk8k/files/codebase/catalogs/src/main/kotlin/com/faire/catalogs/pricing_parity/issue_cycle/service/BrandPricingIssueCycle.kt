package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.persistence.ReadSession
import org.joda.time.DateTime

/**
 * Immutable, session-free view of one [DbBrandPricingIssueCycle] row.
 * Ingestion timestamps stay on the entity; [isEnforcement] is encoded by [program]
 * so cooldown logic does not re-read POPP.
 */
internal data class BrandPricingIssueCycle(
    val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val brandToken: Token<BRAND>,
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val cooldownStartsAt: DateTime?,
    val actionDeadlineAt: DateTime?,
    val countAsViolation: Boolean,
) {
    fun isOpen(): Boolean = windowEnd == null

    fun isEnforcement(): Boolean = program.isEnforcement()

    companion object {
        fun from(session: ReadSession, dbCycle: DbBrandPricingIssueCycle): BrandPricingIssueCycle {
            return BrandPricingIssueCycle(
                token = dbCycle.token,
                brandToken = dbCycle.brandToken,
                program = dbCycle.program,
                windowStart = dbCycle.windowStart,
                windowEnd = dbCycle.windowEnd,
                closeReason = dbCycle.closeReason,
                cooldownStartsAt = dbCycle.cooldownStartsAt,
                actionDeadlineAt = dbCycle.actionDeadlineAt,
                countAsViolation = dbCycle.countAsViolation,
            )
        }
    }
}

internal fun PricingProgram.isEnforcement(): Boolean = when (this) {
    WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT -> true
    OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> false
}

internal fun PricingProgram.hasActionDeadline(): Boolean = when (this) {
    MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT -> true
    WSP_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> false
}
