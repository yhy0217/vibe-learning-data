package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import java.time.LocalDate

internal data class PreorderDateTextMatch(
    val patternName: PreorderDatePatternName,
    val compactKeyword: String,
    val keywordOrigin: PreorderDateKeywordOrigin,
)

internal data class ParsedPreorderShipWindow(
    val source: PreorderDateSource,
    val interval: DateInterval,
    val textMatch: PreorderDateTextMatch?,
)

internal data class ParsedPreorderDeadlineDate(
    val source: PreorderDateSource,
    val date: LocalDate,
    val textMatch: PreorderDateTextMatch?,
)
