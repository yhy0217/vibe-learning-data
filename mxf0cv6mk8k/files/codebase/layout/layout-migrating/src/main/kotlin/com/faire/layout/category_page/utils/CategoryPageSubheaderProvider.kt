package com.faire.layout.category_page.utils

import com.faire.address.Country
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.navigation.NavigationTreeSetting.FLASH_SALES_POWER_USER_250219
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.localization.StringTranslator
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** We do not expect use this to more than a few path identifiers before switching to SDUI, so taking a less scalable
 * approach here.
 * */
@Singleton
class CategoryPageSubheaderProvider @Inject internal constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) {
    fun getSubHeader(pathIdentifier: String): String? {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        // We do not expect to use this for other special path identifiers before we switch to SDUI
        return when {
            pathIdentifier.startsWith(BESTSELLERS) ||
                pathIdentifier.endsWith(BESTSELLERS) ->
                if (retailerToken != null) {
                    stringTranslator.get("bestsellers_category.educational_content.web_description")
                } else {
                    // the mobile description is the old one, we will continue using it on mobile but web has a new one under XP
                    stringTranslator.get("bestsellers_category.educational_content.mobile_description")
                }
            pathIdentifier == SALE -> getSaleSubHeader(retailerToken)
            pathIdentifier.endsWith(ECO_FRIENDLY_PRODUCTS) ->
                stringTranslator.get("eco_friendly_definition_banner.description")
            pathIdentifier.startsWith(SHOWROOM) ->
                stringTranslator.get("showroom_page.core_value_props_banner.main_text")
            pathIdentifier == TRENDING_PRODUCTS || pathIdentifier.startsWith("$TRENDING_PRODUCTS|") ->
                stringTranslator.get("categories.trending_subtitle")
            pathIdentifier == LOCAL_PRODUCTS || pathIdentifier.startsWith("$LOCAL_PRODUCTS|") ->
                retailerToken?.let { getLocalSubheader(it) }
            pathIdentifier == CUSTOM_PRODUCTS || pathIdentifier.startsWith("$CUSTOM_PRODUCTS|") ->
                stringTranslator.get("categories.custom_subtitle")
            else -> null
        }
    }

    private fun getLocalSubheader(retailerToken: Token<RETAILER>): String? {
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return null
        val country = retailer.bestAddressCountry() ?: retailer.country()
        val state = retailer.bestAddressState()

        return when {
            // USA/Canada: show state/province name
            (country == Country.USA || country == Country.CAN) && state != null -> {
                val stateName = stringTranslator.getStateOrProvinceName(state)
                stringTranslator.get("layout.homepage_shortcuts.based_in_state_brands", stateName)
            }
            // Other countries: show country name
            country != null -> stringTranslator.get(getCountryKey(country))
            else -> return null
        }
    }

    private fun getCountryKey(country: Country): String {
        return when (country) {
            Country.USA -> "layout.homepage_shortcuts.based_in_country_brands.us"
            Country.CAN -> "layout.homepage_shortcuts.based_in_country_brands.canada"
            Country.AUS -> "layout.homepage_shortcuts.based_in_country_brands.australia"
            // List of countries where Faire has launched in Europe
            Country.AUT -> "layout.homepage_shortcuts.based_in_country_brands.austria"
            Country.BEL -> "layout.homepage_shortcuts.based_in_country_brands.belgium"
            Country.CHE -> "layout.homepage_shortcuts.based_in_country_brands.switzerland"
            Country.DEU -> "layout.homepage_shortcuts.based_in_country_brands.germany"
            Country.DNK -> "layout.homepage_shortcuts.based_in_country_brands.denmark"
            Country.ESP -> "layout.homepage_shortcuts.based_in_country_brands.spain"
            Country.FIN -> "layout.homepage_shortcuts.based_in_country_brands.finland"
            Country.FRA -> "layout.homepage_shortcuts.based_in_country_brands.france"
            Country.IRL -> "layout.homepage_shortcuts.based_in_country_brands.ireland"
            Country.ITA -> "layout.homepage_shortcuts.based_in_country_brands.italy"
            Country.LUX -> "layout.homepage_shortcuts.based_in_country_brands.luxembourg"
            Country.NLD -> "layout.homepage_shortcuts.based_in_country_brands.netherlands"
            Country.NOR -> "layout.homepage_shortcuts.based_in_country_brands.norway"
            Country.SWE -> "layout.homepage_shortcuts.based_in_country_brands.sweden"
            Country.GBR -> "layout.homepage_shortcuts.based_in_country_brands.uk"
            else -> "layout.homepage_shortcuts.based_in_country_brands.generic"
        }
    }

    private fun getSaleSubHeader(retailerToken: Token<RETAILER>?): String {
        return if (retailerToken?.let { settings.get(it, FLASH_SALES_POWER_USER_250219) } == true) {
            stringTranslator.get("sale_category.subheader.flash_sales_power_user")
        } else {
            stringTranslator.get("sale_category.subheader")
        }
    }
}
