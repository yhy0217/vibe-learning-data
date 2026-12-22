package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue

/**
 * The pricing programs an MSRP mispricing issue counts toward. An issue can belong to several programs,
 * e.g. a non-egregious OVERPRICED brand website issue is both [MSRP_ENFORCEMENT] and
 * [OVERPRICE_REMEDIATION]; no MSRP issue belongs to [WSP_ENFORCEMENT].
 */
internal object MsrpIssueProgramResolver {
    fun programsFor(issue: MsrpMispricingIssueSnapshot): Set<PricingProgram> =
        programsFor(issue.issueType, issue.source, issue.isEgregious)

    fun programsFor(issue: MsrpMispricingIssue): Set<PricingProgram> =
        programsFor(issue.issueType, issue.source, issue.isEgregious == true)

    private fun programsFor(
        issueType: ProductUniverseProductOptionPriceIssueType,
        source: ProductUniverseProductOptionPriceSource,
        isEgregious: Boolean,
    ): Set<PricingProgram> = PricingProgram.entries.filterTo(mutableSetOf()) { program ->
        when (program) {
            WSP_ENFORCEMENT -> false
            MSRP_ENFORCEMENT -> issueType == OVERPRICED && source != AMAZON
            AMAZON_ENFORCEMENT -> issueType == OVERPRICED && source == AMAZON
            OVERPRICE_REMEDIATION -> issueType == OVERPRICED && !isEgregious
            UNDERPRICE_REMEDIATION -> issueType == UNDERPRICED && !isEgregious
        }
    }
}
