package com.faire.layout.brand_page.referral_tile

import com.faire.common.toDateTime
import com.faire.proto.brand.referral_candidates.ReferralCandidateRowContext
import com.faire.proto.brand.referral_candidates.ReferralCandidateViewWindow
import com.faire.proto.brand.referral_candidates.SelectTopReferralCandidateResponse
import com.faire.proto.brand.referral_candidates.ServedReferralCandidate
import com.faire.proto.brand.referral_candidates.WithheldReferralCandidate

internal object ReferralTileServingDecisionMapper {
    fun fromWire(response: SelectTopReferralCandidateResponse): ReferralTileServingDecision? {
        val served = response.served
        if (served != null) return served(served)

        return response.withheld?.let(::withheld)
    }

    private fun served(served: ServedReferralCandidate): ReferralTileServingDecision.Served? {
        return ReferralTileServingDecision.Served(
            candidate = ReferralTileCandidate(
                displayName = served.displayName ?: return null,
                inputRequired = served.inputRequired ?: return null,
                heroImage = served.heroImage ?: return null,
                avatarImage = served.avatarImage,
                maxReward = served.maxReward ?: return null,
                priorReferralSentAt = served.priorReferralSentAt?.toDateTime(),
                row = served.row?.let(::row) ?: return null,
            ),
            viewWindow = served.viewWindow?.let(::viewWindow) ?: return null,
        )
    }

    private fun withheld(withheld: WithheldReferralCandidate): ReferralTileServingDecision.Withheld? {
        val eligibleForAssignment = withheld.eligibleForAssignment ?: return null
        val topRow = withheld.topRow?.let(::row)
        if (eligibleForAssignment && (topRow == null || withheld.suppressedReason == null)) return null
        return ReferralTileServingDecision.Withheld(
            reason = withheld.reason ?: return null,
            suppressedReason = withheld.suppressedReason,
            topRow = topRow,
            viewWindow = withheld.viewWindow?.let(::viewWindow),
            eligibleForAssignment = eligibleForAssignment,
        )
    }

    private fun row(row: ReferralCandidateRowContext): ReferralTileRowContext? {
        return ReferralTileRowContext(
            entityType = row.entityType ?: return null,
            entityToken = row.entityToken ?: return null,
            etlRunAt = row.etlRunAt?.toDateTime(),
            sourceType = ReferralTileSourceType.fromWire(row.sourceType ?: return null),
            heroImageType = row.heroImageType ?: return null,
            serverRankIndex = row.serverRankIndex,
        )
    }

    private fun viewWindow(viewWindow: ReferralCandidateViewWindow): ReferralTileViewWindow? {
        return ReferralTileViewWindow(
            windowViews = viewWindow.windowViews ?: return null,
            pinGeneration = viewWindow.pinGeneration ?: return null,
        )
    }
}
