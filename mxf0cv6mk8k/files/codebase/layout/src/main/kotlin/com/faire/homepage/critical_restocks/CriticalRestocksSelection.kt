package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.RankingCandidateDebugInfo
import org.joda.time.DateTime

internal sealed interface CriticalRestocksSelection {
    data class Selected(
        val arm: Arm,
        val products: List<SelectedProduct>,
        val dueScoresComputedAt: DateTime,
    ) : CriticalRestocksSelection

    data class Suppressed(val reason: SuppressReason) : CriticalRestocksSelection

    data class SelectedProduct(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
        val dueFinal: Double,
        val pinned: Boolean,
        val rankingDebugInfo: RankingCandidateDebugInfo? = null,
        val dlv2Score: Double? = null,
    )

    enum class Arm { CONTROL, TREATMENT }

    enum class SuppressReason {
        DISABLED,
        NO_SCORES,
        SCORE_STALE,
        SCORE_UNAVAILABLE,
        BELOW_GATE,
        BELOW_MIN_BRANDS,
        POS_LINKED,
        ERROR,
    }
}
