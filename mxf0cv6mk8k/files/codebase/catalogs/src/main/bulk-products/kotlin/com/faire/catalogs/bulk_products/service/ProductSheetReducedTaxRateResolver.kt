package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.common.ReducedTaxRate
import com.faire.proto.data.TaxConfiguration

internal sealed interface ProductSheetTaxProfileChange {
    data class Set(val taxConfiguration: TaxConfiguration) : ProductSheetTaxProfileChange
    data object Clear : ProductSheetTaxProfileChange
    data object Unchanged : ProductSheetTaxProfileChange
}

internal object ProductSheetReducedTaxRateResolver {
    fun sheetRateForExport(
        rates: List<ReducedTaxRate>,
        pickerCountry: Country?,
    ): ReducedTaxRate? {
        if (rates.isEmpty()) {
            return null
        }
        if (rates.size == 1) {
            return rates.single()
        }
        return rates.singleOrNull { it.country == pickerCountry } ?: rates.first()
    }

    fun nextProfile(
        existingRates: List<ReducedTaxRate>,
        incomingSheetRate: ReducedTaxRate?,
        pickerCountry: Country?,
    ): ProductSheetTaxProfileChange {
        if (incomingSheetRate != null) {
            if (matchesExportedPercentage(existingRates, incomingSheetRate, pickerCountry)) {
                return ProductSheetTaxProfileChange.Unchanged
            }
            val merged = existingRates.filter { it.country != incomingSheetRate.country } + incomingSheetRate
            return changeFor(existingRates, merged)
        }
        if (existingRates.size == 1) {
            return ProductSheetTaxProfileChange.Clear
        }
        val pickerRate = existingRates.singleOrNull { it.country == pickerCountry }
            ?: return ProductSheetTaxProfileChange.Unchanged
        return changeFor(
            existingRates = existingRates,
            nextRates = existingRates.filter { it.country != pickerRate.country },
        )
    }

    private fun matchesExportedPercentage(
        existingRates: List<ReducedTaxRate>,
        incomingSheetRate: ReducedTaxRate,
        pickerCountry: Country?,
    ): Boolean {
        val exportedRate = sheetRateForExport(existingRates, pickerCountry) ?: return false
        return incomingSheetRate.country != exportedRate.country && incomingSheetRate.rate == exportedRate.rate
    }

    private fun changeFor(
        existingRates: List<ReducedTaxRate>,
        nextRates: List<ReducedTaxRate>,
    ): ProductSheetTaxProfileChange {
        if (nextRates.toSet() == existingRates.toSet()) {
            return ProductSheetTaxProfileChange.Unchanged
        }
        if (nextRates.isEmpty()) {
            return ProductSheetTaxProfileChange.Clear
        }
        return ProductSheetTaxProfileChange.Set(toTaxConfiguration(nextRates))
    }

    private fun toTaxConfiguration(rates: List<ReducedTaxRate>): TaxConfiguration {
        return TaxConfiguration(countryRates = rates.associate { it.country.iso3166alpha3.name to it.rate })
    }
}
