package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

/**
 * This job is used to backfill the homepage layout calculator for a given set of recommenders.
 */
class HomepageLayoutCalculatorBackfillJob(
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
