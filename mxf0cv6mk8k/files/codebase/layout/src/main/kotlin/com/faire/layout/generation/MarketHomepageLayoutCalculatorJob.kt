package com.faire.layout.generation

import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement

class MarketHomepageLayoutCalculatorJob(
    identifier: String,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int = 0,
    localeKey: LocaleKey?,
) : LayoutCalculatorV2Job(
    identifier = identifier,
    displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
    recommenderClassesToUpdate = recommenderClassesToUpdate,
    refreshThresholdHours = refreshThresholdHours,
    localeKey = localeKey,
)
