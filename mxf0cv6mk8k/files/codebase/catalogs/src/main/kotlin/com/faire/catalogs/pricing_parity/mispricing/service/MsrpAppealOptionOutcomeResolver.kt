package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome

internal object MsrpAppealOptionOutcomeResolver {
    /**
     * Whether an open issue resolves in the brand's favour when its brand-level appeal is decided
     * (issue → REJECTED, i.e. the brand's rejection of the flag is upheld). Applies both to APPEALED
     * egregious issues and to non-egregious issues left PENDING at appeal-all submission. A reviewed
     * ACCEPTED wins; a reviewed REJECTED keeps enforcing (→ PENDING); an unreviewed option inherits
     * the overall APPROVED / REJECTED decision.
     */
    fun isBrandAppealUpheld(
        optionOutcome: MsrpAppealProductOptionOutcome?,
        appealDecision: CatalogMsrpAppealDecision,
    ): Boolean = when (optionOutcome) {
        MsrpAppealProductOptionOutcome.ACCEPTED -> true
        MsrpAppealProductOptionOutcome.REJECTED -> false
        null -> appealDecision == CatalogMsrpAppealDecision.APPROVED
    }
}
