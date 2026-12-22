package com.faire.layout.top_reordered

import com.faire.badges.top_reordered.SalesInsightTier

internal object ReorderTierMapper {
    fun SalesInsightTier.toReorderTier(): ReorderTier = when (this) {
        SalesInsightTier.TOP_1 -> ReorderTier.TOP_1
        SalesInsightTier.TOP_5 -> ReorderTier.TOP_5
        SalesInsightTier.TOP_10 -> ReorderTier.TOP_10
        SalesInsightTier.TOP_15 -> ReorderTier.TOP_15
        SalesInsightTier.TOP_20 -> ReorderTier.TOP_20
    }
}
