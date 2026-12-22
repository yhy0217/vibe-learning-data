package com.faire.layout.recommendations.sdui

internal object GridFillCalculator {
    /**
     * Caps to [maxRows] full rows of [columns]. Keeps a partial first row when there are fewer
     * products than [columns] so a tiny catalog can still render; drops an incomplete last row
     * otherwise (7 → 5, 11 → 10) so clip `maxRows` is not left with empty cells.
     */
    fun completeRowCount(
        availableProductCount: Int,
        columns: Int,
        maxRows: Int,
    ): Int {
        val capped = minOf(availableProductCount, columns * maxRows)
        return if (capped < columns) {
            capped
        } else {
            (capped / columns) * columns
        }
    }
}
