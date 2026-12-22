package com.faire.catalogs.pricing_parity.msrp_appeals

import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.pricing_parity.msrp_appeals.service.MsrpAppealDecisionResolver.resolveDecision
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val APPROVAL_THRESHOLD_PCT = 0.7

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDecisionResolverTest {

    @Test
    fun `approves when the accepted share is above the threshold`() {
        val outcomes = outcomes(acceptedCount = 8, rejectedCount = 2)

        val decision = resolveDecision(
            assignedPriceTokens = outcomes.keys,
            outcomesByPriceToken = outcomes,
            approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
        )

        assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
    }

    @Test
    fun `approves when the accepted share meets the threshold exactly`() {
        val outcomes = outcomes(acceptedCount = 7, rejectedCount = 3)

        val decision = resolveDecision(
            assignedPriceTokens = outcomes.keys,
            outcomesByPriceToken = outcomes,
            approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
        )

        assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
    }

    @Test
    fun `rejects when the accepted share is below the threshold`() {
        val outcomes = outcomes(acceptedCount = 6, rejectedCount = 4)

        val decision = resolveDecision(
            assignedPriceTokens = outcomes.keys,
            outcomesByPriceToken = outcomes,
            approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
        )

        assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.REJECTED)
    }

    @Test
    fun `approves an appeal with no options assigned for review`() {
        val decision = resolveDecision(
            assignedPriceTokens = setOf(),
            outcomesByPriceToken = mapOf(),
            approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
        )

        assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
    }

    @Test
    fun `rejects a submission that leaves an assigned option unreviewed`() {
        val reviewedToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val unreviewedToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()

        assertThatThrownBy {
            resolveDecision(
                assignedPriceTokens = setOf(reviewedToken, unreviewedToken),
                outcomesByPriceToken = mapOf(reviewedToken to MsrpAppealProductOptionOutcome.ACCEPTED),
                approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
            )
        }.isBadRequest("Every assigned product option must be reviewed, missing: ${unreviewedToken.id}")
    }

    @Test
    fun `rejects a submission that reviews an option not assigned to the appeal`() {
        val assignedToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val unassignedToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()

        assertThatThrownBy {
            resolveDecision(
                assignedPriceTokens = setOf(assignedToken),
                outcomesByPriceToken = mapOf(
                    assignedToken to MsrpAppealProductOptionOutcome.ACCEPTED,
                    unassignedToken to MsrpAppealProductOptionOutcome.ACCEPTED,
                ),
                approvalThresholdPct = APPROVAL_THRESHOLD_PCT,
            )
        }.isBadRequest(
            "Some reviewed product options are not assigned to this appeal: ${unassignedToken.id}",
        )
    }

    private fun outcomes(
        acceptedCount: Int,
        rejectedCount: Int,
    ): Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, MsrpAppealProductOptionOutcome> {
        val accepted = List(acceptedCount) { MsrpAppealProductOptionOutcome.ACCEPTED }
        val rejected = List(rejectedCount) { MsrpAppealProductOptionOutcome.REJECTED }
        return (accepted + rejected).associateBy { Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() }
    }
}
