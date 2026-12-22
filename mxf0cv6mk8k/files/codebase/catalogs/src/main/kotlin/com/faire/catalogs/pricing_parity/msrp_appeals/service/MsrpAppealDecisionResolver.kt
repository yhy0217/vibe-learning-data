package com.faire.catalogs.pricing_parity.msrp_appeals.service

import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE

/**
 * Derives the appeal-level decision of a submitted MSRP appeal from the senior agent's per-option
 * outcomes. The result is a pure function of the per-option outcomes.
 */
internal object MsrpAppealDecisionResolver {

    /**
     * Requires [outcomesByPriceToken] to cover exactly the options the agent was assigned
     * ([assignedPriceTokens]), then approves the appeal when the share of accepted options meets
     * [approvalThresholdPct]. An appeal with nothing assigned for review is approved.
     */
    fun resolveDecision(
        assignedPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        outcomesByPriceToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, MsrpAppealProductOptionOutcome>,
        approvalThresholdPct: Double,
    ): CatalogMsrpAppealDecision {
        val unreviewedTokens = assignedPriceTokens - outcomesByPriceToken.keys
        requireRequest(unreviewedTokens.isEmpty()) {
            "Every assigned product option must be reviewed, missing: ${joinTokens(unreviewedTokens)}"
        }
        val unassignedTokens = outcomesByPriceToken.keys - assignedPriceTokens
        requireRequest(unassignedTokens.isEmpty()) {
            "Some reviewed product options are not assigned to this appeal: ${joinTokens(unassignedTokens)}"
        }

        if (assignedPriceTokens.isEmpty()) return CatalogMsrpAppealDecision.APPROVED

        val acceptedCount = outcomesByPriceToken.count { (_, outcome) ->
            outcome == MsrpAppealProductOptionOutcome.ACCEPTED
        }
        val meetsThreshold = acceptedCount.toDouble() / assignedPriceTokens.size >= approvalThresholdPct
        return if (meetsThreshold) CatalogMsrpAppealDecision.APPROVED else CatalogMsrpAppealDecision.REJECTED
    }

    private fun joinTokens(tokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>): String =
        tokens.map { it.id }.sorted().joinToString(", ")
}
