package com.faire.pdp.margin_flag

/**
 * A category's median base-WSP margin in one pricing market, as computed by the good margin flag batch.
 * [peerMedianPct] is a fraction (0.55 for 55%), [peerLevel] is `C3`, or `C2` when the batch fell back to the parent
 * category, and [peerCategoryName] is the English name of the category the median covers.
 */
internal data class GoodMarginFlagCategoryMedian(
    val peerMedianPct: Double,
    val peerLevel: String,
    val peerCategoryName: String,
)

/**
 * Reads the good margin flag category medians, keyed by a C3 category path and the market. The batch writes a row
 * for every C3. [get] returns null when there is no median for the pair or the store could not be read.
 */
internal interface GoodMarginFlagCategoryMedianStore {
    fun get(categoryPath: String, market: GoodMarginFlagMarket): GoodMarginFlagCategoryMedian?
}
