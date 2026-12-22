package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job is sent from the backend to trigger a layout calculation for the homepage with high priority.
 * Examples: From updateStyleQuiz
 */
class PriorityHomepageLayoutCalculatorJob(
    identifier: String,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int = 0,
    localeKey: LocaleKey?,
) : LayoutCalculatorV2Job(
    identifier = identifier,
    displayPage = LayoutElement.DisplayPage.HOMEPAGE,
    recommenderClassesToUpdate = recommenderClassesToUpdate,
    refreshThresholdHours = refreshThresholdHours,
    localeKey = localeKey,
)
