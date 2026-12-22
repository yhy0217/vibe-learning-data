package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job is used to calculate the layout for a display page with priority.
 * It will be executed before the regular layout calculator job and will update the layout for the specified display page.
 * Usually in generation endpoint: /api/v3/layout/generate-page-layout
 */
internal class PriorityLayoutCalculatorV2Job(
    identifier: String,
    displayPage: LayoutElement.DisplayPage,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int = 0,
    localeKey: LocaleKey?,
) : LayoutCalculatorV2Job(
    identifier,
    displayPage,
    recommenderClassesToUpdate,
    refreshThresholdHours,
    localeKey,
)
