package com.faire.layout.generation

import com.faire.proto.data.LayoutElement

internal class PriorityCategoryPageLayoutCalculatorJob(
    identifier: String,
    recommenderClassesToUpdate: String? = null,
    refreshThresholdHours: Int = 0,
) : LayoutCalculatorV2Job(
    identifier = identifier,
    displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
    recommenderClassesToUpdate = recommenderClassesToUpdate,
    refreshThresholdHours = refreshThresholdHours,
)
