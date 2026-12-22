package com.faire.seo

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.search.options.MakerValueOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
class BrandValueFilterProcessor @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) {
    fun filterAndReorderBrandValueOptions(
        filterSection: FilterSection,
        userCountry: Country?,
        minimumResultsCount: Int,
        selectedFilterKeys: List<String> = listOf(),
    ): List<FilterOption> {
        val userCountryFilterKeys = MakerValueOption.getMadeInValuesForCountry(userCountry).map { it.key }

        return filterSection.options.asSequence()
            .filter { it.resultsCount?.let { count -> count >= minimumResultsCount } ?: false }
            .filter { option ->
                option.key in userCountryFilterKeys ||
                    option.key !in MakerValueOption.GEO_LOCATION_FILTER_KEYS
            }
            .map { option ->
                val makerValueOption = MakerValueOption.values.firstOrNull { it.key == option.key }
                val displayName = makerValueOption?.displayName(
                    retailer = null,
                    stringTranslator = stringTranslator,
                ) ?: option.displayName

                FilterOption(
                    key = option.key,
                    isSelected = option.key in selectedFilterKeys,
                    displayName = displayName,
                    resultsCount = option.resultsCount,
                )
            }
            .sortedBy { SORTED_BRAND_VALUE_FILTERS[it.key] }
            .toList()
    }

    companion object {
        val SORTED_BRAND_VALUE_FILTERS = (
            listOf(
                MakerValueOption.HandMade.key,
                MakerValueOption.EcoFriendly.key,
                MakerValueOption.NotSoldOnAmazon.key,
                MakerValueOption.WomenOwned.key,
            ) + MakerValueOption.GEO_LOCATION_FILTER_KEYS + listOf(MakerValueOption.Organic.key)
            ).mapIndexed { idx, filterKey -> filterKey to idx }.toMap()

        const val DEFAULT_MINIMUM_BRAND_VALUE_PRODUCT_AMOUNT = 15
        const val MINIMUM_PILLS_TO_SHOW = 3
    }
}
