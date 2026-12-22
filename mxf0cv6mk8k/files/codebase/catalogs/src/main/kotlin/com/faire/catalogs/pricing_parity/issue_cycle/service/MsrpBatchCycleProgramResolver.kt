package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue

private val PROGRAMS_BY_PRIORITY = listOf(
    MSRP_ENFORCEMENT,
    AMAZON_ENFORCEMENT,
    OVERPRICE_REMEDIATION,
    UNDERPRICE_REMEDIATION,
)

internal object MsrpBatchCycleProgramResolver {
    fun programsByPriority(createdIssues: List<MsrpMispricingIssue>): List<PricingProgram> {
        val programs = createdIssues.mapNotNullTo(mutableSetOf()) { programFor(it) }
        return PROGRAMS_BY_PRIORITY.filter { it in programs }
    }

    private fun programFor(issue: MsrpMispricingIssue): PricingProgram? {
        val isEgregious = issue.isEgregious == true
        return when (issue.issueType) {
            OVERPRICED -> when {
                !isEgregious -> OVERPRICE_REMEDIATION
                issue.source == AMAZON -> AMAZON_ENFORCEMENT
                else -> MSRP_ENFORCEMENT
            }
            UNDERPRICED -> if (isEgregious) null else UNDERPRICE_REMEDIATION
        }
    }
}
