package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.issuesAfterLastClose
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.issuesForProgram
import org.joda.time.DateTime

/**
 * Builds [ProgramPass] instances from a refresh input. [candidates] is the program priority order; the
 * calculator opens the first candidate that reports a new pass. [forOpenCycle] rebuilds the pass an open
 * cycle belongs to, or null when the cycle's source is no longer in the snapshot.
 */
internal object ProgramPassFactory {
    fun candidates(input: BrandPricingIssueCycleRefreshInput): List<ProgramPass> {
        return listOfNotNull(
            input.wsp?.let {
                WholesalePricePass(audit = it, catalogProductCount = input.catalogProductCount)
            },
            input.msrpMispricing?.let { toEnforcementPass(MSRP_ENFORCEMENT, it, input, storedDeadlineAt = null) },
            input.msrpMispricing?.let { toEnforcementPass(AMAZON_ENFORCEMENT, it, input, storedDeadlineAt = null) },
            input.msrpMispricing?.let { toRemediationPass(OVERPRICE_REMEDIATION, it, input) },
            input.msrpMispricing?.let { toRemediationPass(UNDERPRICE_REMEDIATION, it, input) },
        )
    }

    fun forOpenCycle(
        openCycle: OpenCycleSnapshot,
        input: BrandPricingIssueCycleRefreshInput,
    ): ProgramPass? {
        return when (openCycle.program) {
            WSP_ENFORCEMENT -> {
                val boundAuditToken = openCycle.sourceAuditToken ?: return null
                input.wsp?.takeIf { it.auditToken == boundAuditToken }?.let {
                    WholesalePricePass(audit = it, catalogProductCount = input.catalogProductCount)
                }
            }
            MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT -> {
                input.msrpMispricing?.let { snapshot ->
                    toEnforcementPass(
                        program = openCycle.program,
                        snapshot = snapshot,
                        input = input,
                        storedDeadlineAt = openCycle.actionDeadlineAt.takeIf { input.policy.isStoredDeadlineReadEnabled },
                    )
                }
            }
            OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> {
                input.msrpMispricing?.let { toRemediationPass(openCycle.program, it, input) }
            }
        }
    }

    private fun toEnforcementPass(
        program: PricingProgram,
        snapshot: MsrpMispricingSnapshot,
        input: BrandPricingIssueCycleRefreshInput,
        storedDeadlineAt: DateTime?,
    ): MsrpEnforcementPass {
        val startedAfterLastClose = issuesAfterLastClose(snapshot.issues, input.history.lastClosedWindowEnd)
        return MsrpEnforcementPass(
            program = program,
            issues = issuesForProgram(startedAfterLastClose, program),
            appeal = snapshot.msrpAppeal.takeIf { program == MSRP_ENFORCEMENT },
            sourceAuditToken = snapshot.msrpSourceAuditToken,
            resolutionDeadlineDays = input.policy.resolutionDeadlineDays,
            storedDeadlineAt = storedDeadlineAt,
            catalogProductCount = input.catalogProductCount,
        )
    }

    private fun toRemediationPass(
        program: PricingProgram,
        snapshot: MsrpMispricingSnapshot,
        input: BrandPricingIssueCycleRefreshInput,
    ): MsrpRemediationPass {
        val startedAfterLastClose = issuesAfterLastClose(snapshot.issues, input.history.lastClosedWindowEnd)
        return MsrpRemediationPass(
            program = program,
            issues = issuesForProgram(startedAfterLastClose, program),
        )
    }
}
