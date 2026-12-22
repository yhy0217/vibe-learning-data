package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job happens triggers a homepage refresh for active retailers when specific endpoints are called.
 * This is to ensure that the homepage is refreshed at least every refreshThresholdHours,
 */
internal class HomepageLayoutCalculatorRefreshJob(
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
