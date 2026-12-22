package com.faire.catalogs.bulk_products.service

import kotlin.math.ceil

private const val LINE_HEIGHT_POINTS = 15F
private const val ROW_PADDING_POINTS = 6F

internal object InstructionsRowHeightCalculator {
    fun heightInPoints(text: String, columnWidthCharacters: Int): Float {
        val lineCount = text.lineSequence().sumOf { line ->
            maxOf(1, ceil(line.length.toDouble() / columnWidthCharacters).toInt())
        }
        return lineCount * LINE_HEIGHT_POINTS + ROW_PADDING_POINTS
    }
}
