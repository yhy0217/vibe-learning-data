package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries.FeedbackAppealRef
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private const val APPEAL_LOOKUP_BATCH_SIZE = 500

internal object MsrpAppealDeniedProductCounter {
    fun count(session: ReadSession, brandToken: Token<BRAND>, currency: CurrencyUnit?): Long {
        if (!MsrpViolationAppealQueries.hasRejectedAppeal(session, brandToken)) return 0L

        val deniedProducts = mutableSetOf<Token<PRODUCT>>()
        ProductUniverseProductOptionPriceQueries.forEachEgregiousPendingOverpricedIssuePage(
            session = session,
            brandToken = brandToken,
            currency = currency,
            pageSize = APPEAL_LOOKUP_BATCH_SIZE,
        ) { issues ->
            val feedbackByIssue = MispricingResolutionFeedbackIssueQueries.findFeedbackTokensByPriceTokens(
                session = session,
                priceTokens = issues.mapToSet { it.issueToken },
            )
            val appealByFeedback = feedbackByIssue.values.asSequence().flatten().distinct()
                .chunked(APPEAL_LOOKUP_BATCH_SIZE)
                .flatMap { feedbackTokens ->
                    MsrpViolationAppealQueries.findRefsByBrandTokenAndFeedbackTokens(session, brandToken, feedbackTokens.toSet())
                }
                .associateBy { it.feedbackToken }
            for (issue in issues) {
                val appeals = feedbackByIssue[issue.issueToken].orEmpty()
                    .mapNotNull { appealByFeedback[it] }
                if (hasCurrentDenial(appeals, issue.reopenedAt)) {
                    deniedProducts.add(issue.productToken)
                }
            }
        }
        return deniedProducts.size.toLong()
    }

    private fun hasCurrentDenial(appeals: List<FeedbackAppealRef>, reopenedAt: DateTime?): Boolean {
        val latestSubmission = appeals.maxOfOrNull { it.createdAt } ?: return false
        if (reopenedAt != null && !latestSubmission.isAfter(reopenedAt)) return false
        if (appeals.any { it.decision == null }) return false
        return appeals.none {
            it.createdAt == latestSubmission && it.decision != CatalogMsrpAppealDecision.REJECTED
        }
    }
}
