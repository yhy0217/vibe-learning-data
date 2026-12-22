package com.faire.search

internal object ProductSearchFirstPageResolver {
    data class SectionTreatment(
        val isFirstPage: Boolean,
        val numTilesRequiredForInteractivity: Int,
        val settingsToAssignOnFirstProductView: Set<String>,
    )

    fun resolve(
        isFirstPage: Boolean,
        numTilesRequiredForInteractivity: Int,
        settingsToAssignOnFirstProductView: Set<String>,
        precedingTileCount: Int,
    ): SectionTreatment {
        return if (precedingTileCount == 0) {
            SectionTreatment(
                isFirstPage = isFirstPage,
                numTilesRequiredForInteractivity = numTilesRequiredForInteractivity,
                settingsToAssignOnFirstProductView = settingsToAssignOnFirstProductView,
            )
        } else {
            SectionTreatment(
                isFirstPage = false,
                numTilesRequiredForInteractivity = (numTilesRequiredForInteractivity - precedingTileCount).coerceAtLeast(0),
                settingsToAssignOnFirstProductView = setOf(),
            )
        }
    }
}
