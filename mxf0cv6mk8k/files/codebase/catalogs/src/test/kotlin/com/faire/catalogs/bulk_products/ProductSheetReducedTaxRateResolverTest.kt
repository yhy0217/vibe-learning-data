package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.bulk_products.service.ProductSheetReducedTaxRateResolver
import com.faire.catalogs.bulk_products.service.ProductSheetTaxProfileChange
import com.faire.common.ReducedTaxRate.AUT_10_VAT
import com.faire.common.ReducedTaxRate.GBR_0_VAT
import com.faire.common.ReducedTaxRate.GBR_5_VAT
import com.faire.common.ReducedTaxRate.IRL_0_VAT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TaxConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductSheetReducedTaxRateResolverTest {
    @Test
    fun `export uses the only rate when the profile is single country`() {
        assertThat(ProductSheetReducedTaxRateResolver.sheetRateForExport(listOf(IRL_0_VAT), Country.GBR)).isEqualTo(IRL_0_VAT)
    }

    @Test
    fun `export uses the picker country rate when the profile has multiple countries`() {
        assertThat(ProductSheetReducedTaxRateResolver.sheetRateForExport(listOf(GBR_5_VAT, IRL_0_VAT), Country.GBR)).isEqualTo(GBR_5_VAT)
    }

    @Test
    fun `export does not treat extra countries as empty`() {
        assertThat(ProductSheetReducedTaxRateResolver.sheetRateForExport(listOf(GBR_0_VAT, IRL_0_VAT), pickerCountry = null)).isEqualTo(GBR_0_VAT)
    }

    @Test
    fun `setting a picker rate merges into extra countries`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(GBR_0_VAT, IRL_0_VAT),
            incomingSheetRate = GBR_5_VAT,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(
            ProductSheetTaxProfileChange.Set(TaxConfiguration(countryRates = mapOf("GBR" to 0.05, "IRL" to 0.0))),
        )
    }

    @Test
    fun `reimporting the picker rate is a no-op for a two country profile`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(GBR_0_VAT, IRL_0_VAT),
            incomingSheetRate = GBR_0_VAT,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(ProductSheetTaxProfileChange.Unchanged)
    }

    @Test
    fun `blank cell does not clear extra countries`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(GBR_0_VAT, IRL_0_VAT),
            incomingSheetRate = null,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(
            ProductSheetTaxProfileChange.Set(TaxConfiguration(countryRates = mapOf("IRL" to 0.0))),
        )
    }

    @Test
    fun `blank cell clears a single country profile`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(GBR_5_VAT),
            incomingSheetRate = null,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(ProductSheetTaxProfileChange.Clear)
    }

    @Test
    fun `blank cell on a new product is a no-op`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(),
            incomingSheetRate = null,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(ProductSheetTaxProfileChange.Unchanged)
    }

    @Test
    fun `reimporting an untagged single country rate does not add the picker country`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(IRL_0_VAT),
            incomingSheetRate = GBR_0_VAT,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(ProductSheetTaxProfileChange.Unchanged)
    }

    @Test
    fun `changing an untagged single country rate writes the picker country rate`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(IRL_0_VAT),
            incomingSheetRate = GBR_5_VAT,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(
            ProductSheetTaxProfileChange.Set(TaxConfiguration(countryRates = mapOf("IRL" to 0.0, "GBR" to 0.05))),
        )
    }

    @Test
    fun `blank cell does not remove a country when the picker country is absent`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(IRL_0_VAT, AUT_10_VAT),
            incomingSheetRate = null,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(ProductSheetTaxProfileChange.Unchanged)
    }

    @Test
    fun `setting a rate on a new product writes that country only`() {
        val change = ProductSheetReducedTaxRateResolver.nextProfile(
            existingRates = listOf(),
            incomingSheetRate = GBR_5_VAT,
            pickerCountry = Country.GBR,
        )

        assertThat(change).isEqualTo(
            ProductSheetTaxProfileChange.Set(TaxConfiguration(countryRates = mapOf("GBR" to 0.05))),
        )
    }
}
