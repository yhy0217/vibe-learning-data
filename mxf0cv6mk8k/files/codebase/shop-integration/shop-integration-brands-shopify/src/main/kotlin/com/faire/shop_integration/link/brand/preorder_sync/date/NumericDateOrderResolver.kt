package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.address.Country
import com.faire.proto.languages.Language

internal object NumericDateOrderResolver {
    private val MONTH_FIRST_COUNTRIES = setOf(Country.USA)

    private val DAY_FIRST_COUNTRIES = setOf(
        Country.GBR,
        Country.IRL,
        Country.AUS,
        Country.NZL,
        Country.FRA,
        Country.DEU,
        Country.AUT,
        Country.CHE,
        Country.LIE,
        Country.BEL,
        Country.LUX,
        Country.NLD,
        Country.ITA,
        Country.ESP,
        Country.PRT,
        Country.GRC,
        Country.CYP,
        Country.MLT,
        Country.SWE,
        Country.DNK,
        Country.NOR,
        Country.FIN,
        Country.EST,
        Country.LVA,
        Country.POL,
        Country.CZE,
        Country.SVK,
        Country.SVN,
        Country.HRV,
        Country.ROU,
        Country.BGR,
    )

    private val DAY_FIRST_LANGUAGES = setOf(
        Language.FRA,
        Language.DEU,
        Language.ITA,
        Language.SPA,
        Language.NLD,
        Language.POR,
        Language.SWE,
        Language.DAN,
        Language.POL,
    )

    fun resolve(brandLocale: BrandLocale): NumericDateOrder {
        return when {
            brandLocale.country in MONTH_FIRST_COUNTRIES -> NumericDateOrder.MONTH_FIRST
            brandLocale.country in DAY_FIRST_COUNTRIES -> NumericDateOrder.DAY_FIRST
            brandLocale.shopLanguage in DAY_FIRST_LANGUAGES -> NumericDateOrder.DAY_FIRST
            else -> NumericDateOrder.MONTH_FIRST
        }
    }
}
