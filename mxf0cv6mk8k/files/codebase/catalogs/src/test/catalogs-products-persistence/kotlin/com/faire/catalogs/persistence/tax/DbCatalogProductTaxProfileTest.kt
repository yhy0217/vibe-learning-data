package com.faire.catalogs.persistence.tax

import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfile
import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.CAN_0_CANADIAN_TAX
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.tax.ProductTaxProfileEvent
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.SubNationalTaxOverride
import com.faire.proto.data.SubNationalTaxOverride.OverrideType.EXEMPT
import com.google.common.hash.HashCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class DbCatalogProductTaxProfileTest {
    private val reducedRatesSha256Hash = HashCode.fromBytes(
        ReducedTaxRate.hashReducedTaxRates(listOf(CAN_0_CANADIAN_TAX)),
    ).toString()

    @Test
    fun `sync copies country tax treatment from event`() {
        val exemptInBritishColumbiaAndOntario = ProductCountryTaxTreatment(
            canada = CanadaTaxTreatment(
                subNationalOverrides = CanadaSubNationalOverrides(
                    overrides = mapOf(
                        "BC" to SubNationalTaxOverride(type = EXEMPT),
                        "ON" to SubNationalTaxOverride(type = EXEMPT),
                    ),
                ),
            ),
        )
        val entity = DbCatalogProductTaxProfile()

        entity.sync(
            ProductTaxProfileEvent(
                reducedRatesSha256Hash = reducedRatesSha256Hash,
                reducedRates = listOf(),
                countryTaxTreatment = exemptInBritishColumbiaAndOntario,
            ),
        )

        assertThat(entity.countryTaxTreatment).isEqualTo(exemptInBritishColumbiaAndOntario)
    }

    @Test
    fun `sync keeps country tax treatment null when event has none`() {
        val entity = DbCatalogProductTaxProfile()

        entity.sync(
            ProductTaxProfileEvent(
                reducedRatesSha256Hash = reducedRatesSha256Hash,
                reducedRates = listOf(CAN_0_CANADIAN_TAX.name),
            ),
        )

        with(entity) {
            assertThat(countryTaxTreatment).isNull()
            assertThat(reduceRatesSha256Hash).isEqualTo(HashCode.fromString(reducedRatesSha256Hash).asBytes())
        }
    }
}
