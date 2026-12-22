package com.faire.layout.homepage.page_generation

/**
 * Parameters to backfill.
 * All are optional.
 *
 * @param recommenders When specified and the recommender exists in the current retailer's
 * template, run the recommend() function in each specified recommender. Default to full homepage refresh.
 * @param displayPageName When set to the enum name of [com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2]
 * (the string `"FAIRE_MARKET_HOMEPAGE_V2"`), publish market homepage jobs; otherwise standard homepage jobs.
 * Stored as [String] rather than the proto enum so Backfila can serialize backfill parameters.
 * @param retailerTokens Optional comma-separated retailer tokens for a point-fix backfill. When omitted, the
 * backfill runs for active retailers; when provided, the backfill runs only for these retailer tokens.
 */
data class HomepageForceGeneratorParameters(
    val recommenders: String? = null,
    val displayPageName: String? = null,
    val retailerTokens: String? = null,
)
