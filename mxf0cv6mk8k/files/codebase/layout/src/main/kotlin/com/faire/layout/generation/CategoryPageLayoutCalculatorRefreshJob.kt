package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job happens triggers category refreshes every refreshThresholdHours for active retailers
 */
internal class CategoryPageLayoutCalculatorRefreshJob(
    identifier: String,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int = 0,
    localeKey: LocaleKey? = null,
) : LayoutCalculatorV2Job(
    identifier = identifier,
    displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
    recommenderClassesToUpdate = recommenderClassesToUpdate,
    refreshThresholdHours = refreshThresholdHours,
    localeKey = localeKey,
)
