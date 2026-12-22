package com.faire.catalogs.products.service

import com.faire.proto.data.TaxConfiguration
import com.faire.taxes.utils.VatUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RequestedTaxConfigurationResolver @Inject constructor(
    private val vatUtils: VatUtils,
) {
    fun resolve(taxConfiguration: TaxConfiguration?): TaxConfiguration? {
        if (taxConfiguration == null) {
            return null
        }
        val countryRates = taxConfiguration.countryRates.filterNot { vatUtils.isDefaultVatRate(it.key, it.value) }
        if (countryRates.isEmpty() && taxConfiguration.canada == null) {
            return null
        }
        return taxConfiguration.copy(countryRates = countryRates)
    }
}
