package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job happens triggers a homepage refresh for retailers who have not had their homepage refreshed in many days
 */
class HomepageLayoutCalculatorInactiveJob(
    identifier: String,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int,
    displayPage: LayoutElement.DisplayPage,
    localeKey: LocaleKey?,
) : LayoutCalculatorV2Job(
    identifier = identifier,
    displayPage = displayPage,
    recommenderClassesToUpdate = recommenderClassesToUpdate,
    refreshThresholdHours = refreshThresholdHours,
    localeKey = localeKey,
)
