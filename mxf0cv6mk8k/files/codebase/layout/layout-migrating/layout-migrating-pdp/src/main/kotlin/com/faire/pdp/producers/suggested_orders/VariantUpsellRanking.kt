package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token

data class VariantUpsellRanking(
    val sizeCount: Int?,
    val showAllSizes: Boolean,
    val styles: List<RankedStyle>,
) {
    data class RankedStyle(
        val score: Long,
        val options: List<RankedOption>,
    )

    data class RankedOption(
        val token: Token<*>,
        val score: Long,
    )

    companion object {
        val UNRANKED = VariantUpsellRanking(sizeCount = null, showAllSizes = false, styles = listOf())
    }
}
