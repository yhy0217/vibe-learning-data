package com.faire.pdp.margin_flag

import com.faire.address.Country
import com.faire.address.isInCountryGroup
import com.faire.proto.data.CountryGroup

/**
 * The pricing markets the good margin flag batch computes category medians for. [name] is the `market` sort key of
 * the category medians table.
 */
internal enum class GoodMarginFlagMarket {
    USA,
    CAN,
    MEX,
    GBR,
    AUS,
    NZL,
    EUROPEAN_UNION,
    NOR_CHE,
}

/**
 * Maps a retailer country to its [GoodMarginFlagMarket]: the six single-country price regions map to themselves, the
 * EU-27 to [GoodMarginFlagMarket.EUROPEAN_UNION], and Norway and Switzerland to [GoodMarginFlagMarket.NOR_CHE].
 * Countries outside the eight markets have no median.
 */
internal object GoodMarginFlagMarketResolver {
    private val SINGLE_COUNTRY_MARKETS = mapOf(
        Country.USA to GoodMarginFlagMarket.USA,
        Country.CAN to GoodMarginFlagMarket.CAN,
        Country.MEX to GoodMarginFlagMarket.MEX,
        Country.GBR to GoodMarginFlagMarket.GBR,
        Country.AUS to GoodMarginFlagMarket.AUS,
        Country.NZL to GoodMarginFlagMarket.NZL,
    )

    private val NOR_CHE_COUNTRIES = setOf(Country.NOR, Country.CHE)

    fun resolve(country: Country): GoodMarginFlagMarket? {
        return when {
            country in SINGLE_COUNTRY_MARKETS -> SINGLE_COUNTRY_MARKETS.getValue(country)
            country.isInCountryGroup(CountryGroup.EUROPEAN_UNION) -> GoodMarginFlagMarket.EUROPEAN_UNION
            country in NOR_CHE_COUNTRIES -> GoodMarginFlagMarket.NOR_CHE
            else -> null
        }
    }
}
