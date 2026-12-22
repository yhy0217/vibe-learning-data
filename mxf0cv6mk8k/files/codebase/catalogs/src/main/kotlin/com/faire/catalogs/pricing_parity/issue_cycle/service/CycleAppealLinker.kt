package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.AppealDecision
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

internal data class CycleWindowSnapshot(
    val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val sourceAuditToken: String?,
)

internal data class MsrpAppealSnapshot(
    val token: Token<MSRP_REVIEW_AUDIT_APPEAL>,
    val submittedAt: DateTime,
    val decision: CatalogMsrpAppealDecision?,
    val decidedAt: DateTime?,
    val decidedByUserToken: Token<USER>?,
    val optionCount: Int,
    val resolvedOptionCount: Int,
)

internal data class WspAppealSnapshot(
    val token: Token<PRICING_VIOLATION_AUDIT_APPEAL>,
    val auditToken: Token<PRICING_VIOLATION_AUDIT>,
    val decision: AppealDecision?,
    val submittedAt: DateTime,
    val decidedAt: DateTime?,
    val decidedByUserToken: Token<USER>?,
    val violationCount: Int,
)

/**
 * Works out which pricing issue cycle each appeal belongs to, since the link is not stored.
 *
 * - An MSRP appeal matches the MSRP_ENFORCEMENT cycles whose window contains its submission: `windowStart <=
 *   submittedAt`, and `submittedAt <= windowEnd` or the cycle is open. This is the rule the cycle code uses
 *   to hold and close cycles on an appeal (`AppealDecisionSnapshot.isInCycle`); other MSRP programs never
 *   receive appeals.
 * - A WSP appeal matches the WSP cycles whose `sourceAuditToken` is the appeal's audit.
 * - No match leaves the appeal unlinked; several matches link it to the one with the latest `windowStart`.
 */
internal object CycleAppealLinker {
    fun link(
        brandToken: Token<BRAND>,
        cycles: List<CycleWindowSnapshot>,
        msrpAppeals: List<MsrpAppealSnapshot>,
        wspAppeals: List<WspAppealSnapshot>,
        userNamesByToken: Map<Token<USER>, String?>,
    ): BrandCycleAppeals {
        val msrpRows = msrpAppeals.map { appeal ->
            val matches = cycles.filter { cycle ->
                cycle.program == MSRP_ENFORCEMENT && cycle.containsSubmission(appeal.submittedAt)
            }
            appeal.toCycleAppeal(
                cycleToken = pickCycle(brandToken, appeal.token.id, matches),
                userNamesByToken = userNamesByToken,
            )
        }
        val wspRows = wspAppeals.map { appeal ->
            val matches = cycles.filter { cycle ->
                cycle.program == WSP_ENFORCEMENT && cycle.sourceAuditToken == appeal.auditToken.id
            }
            appeal.toCycleAppeal(
                cycleToken = pickCycle(brandToken, appeal.token.id, matches),
                userNamesByToken = userNamesByToken,
            )
        }

        return BrandCycleAppeals(
            appeals = (msrpRows + wspRows).sortedWith(
                compareByDescending<CycleAppeal> { it.submittedAt }.thenBy { it.appealToken },
            ),
        )
    }

    private fun CycleWindowSnapshot.containsSubmission(submittedAt: DateTime): Boolean =
        !submittedAt.isBefore(windowStart) && (windowEnd == null || !submittedAt.isAfter(windowEnd))

    private fun pickCycle(
        brandToken: Token<BRAND>,
        appealToken: String,
        matches: List<CycleWindowSnapshot>,
    ): Token<BRAND_PRICING_ISSUE_CYCLE>? {
        val picked = matches.maxWithOrNull(compareBy<CycleWindowSnapshot> { it.windowStart }.thenBy { it.token.id })
            ?: return null
        if (matches.size > 1) {
            logger.warn(
                "pricing_appeal_matches_multiple_cycles",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken,
                    "appealToken" to appealToken,
                    "matchedCycleTokens" to matches.joinToString(",") { it.token.id },
                    "linkedCycleToken" to picked.token,
                ),
            )
        }
        return picked.token
    }

    private fun MsrpAppealSnapshot.toCycleAppeal(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
        userNamesByToken: Map<Token<USER>, String?>,
    ): CycleAppeal {
        val status = when (decision) {
            CatalogMsrpAppealDecision.APPROVED -> CycleAppealStatus.APPROVED
            CatalogMsrpAppealDecision.REJECTED -> CycleAppealStatus.REJECTED
            null -> CycleAppealStatus.PENDING
        }
        return CycleAppeal(
            appealToken = token.id,
            kind = CycleAppealKind.MSRP,
            cycleToken = cycleToken,
            status = status,
            submittedAt = submittedAt,
            decidedAt = decidedAt,
            decidedByName = deciderName(status, decidedByUserToken, userNamesByToken),
            itemCount = optionCount,
            acceptedCount = resolvedOptionCount,
        )
    }

    private fun WspAppealSnapshot.toCycleAppeal(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
        userNamesByToken: Map<Token<USER>, String?>,
    ): CycleAppeal {
        val status = when (decision) {
            AppealDecision.APPROVED -> CycleAppealStatus.APPROVED
            AppealDecision.REJECTED -> CycleAppealStatus.REJECTED
            AppealDecision.APPEAL_DECISION_UNKNOWN, null -> CycleAppealStatus.PENDING
        }
        return CycleAppeal(
            appealToken = token.id,
            kind = CycleAppealKind.WSP,
            cycleToken = cycleToken,
            status = status,
            submittedAt = submittedAt,
            decidedAt = decidedAt,
            decidedByName = deciderName(status, decidedByUserToken, userNamesByToken),
            itemCount = violationCount,
            acceptedCount = null,
        )
    }

    private fun deciderName(
        status: CycleAppealStatus,
        decidedByUserToken: Token<USER>?,
        userNamesByToken: Map<Token<USER>, String?>,
    ): String? {
        if (status == CycleAppealStatus.PENDING || decidedByUserToken == null) return null
        return userNamesByToken[decidedByUserToken]
    }
}
