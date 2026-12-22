package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.CanadaTaxTreatmentValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CanadaFullyReduced
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.SubNationalTaxOverride
import com.faire.proto.data.SubNationalTaxOverride.OverrideType.EXEMPT
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class CanadaTaxTreatmentValidatorTest {
    @Test
    fun `accepts a fully reduced treatment`() {
        assertThatCode { CanadaTaxTreatmentValidator.validate(CanadaTaxTreatment(fullyReduced = CanadaFullyReduced())) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `accepts exempt overrides for every province with provincial tax`() {
        val treatment = provinciallyExempt(listOf("BC", "MB", "NB", "NL", "NS", "ON", "PE", "QC", "SK"))

        assertThatCode { CanadaTaxTreatmentValidator.validate(treatment) }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts overrides with no provinces`() {
        assertThatCode { CanadaTaxTreatmentValidator.validate(provinciallyExempt(listOf())) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `rejects a treatment with no mode`() {
        assertThatThrownBy { CanadaTaxTreatmentValidator.validate(CanadaTaxTreatment()) }
            .isBadRequest("Canada tax treatment must set fullyReduced or subNationalOverrides")
    }

    @Test
    fun `rejects jurisdictions without provincial tax`() {
        assertThatThrownBy { CanadaTaxTreatmentValidator.validate(provinciallyExempt(listOf("BC", "AB", "YT"))) }
            .isBadRequest("Invalid Canada tax treatment jurisdictions: [AB, YT]")
    }

    @Test
    fun `truncates invalid jurisdictions in the error message`() {
        assertThatThrownBy { CanadaTaxTreatmentValidator.validate(provinciallyExempt(listOf("ABCDEFGHIJKL"))) }
            .isBadRequest("Invalid Canada tax treatment jurisdictions: [ABCDEFGH]")
    }

    @Test
    fun `rejects more overrides than provinces with provincial tax`() {
        val treatment = provinciallyExempt((1..10).map { "P$it" })

        assertThatThrownBy { CanadaTaxTreatmentValidator.validate(treatment) }
            .isBadRequest("Canada tax treatment can override at most 9 jurisdictions")
    }

    @Test
    fun `rejects overrides that are not exempt`() {
        val treatment = CanadaTaxTreatment(
            subNationalOverrides = CanadaSubNationalOverrides(
                overrides = mapOf("ON" to SubNationalTaxOverride()),
            ),
        )

        assertThatThrownBy { CanadaTaxTreatmentValidator.validate(treatment) }
            .isBadRequest("Canada tax treatment overrides must be EXEMPT: [ON]")
    }

    private fun provinciallyExempt(provinces: List<String>): CanadaTaxTreatment {
        return CanadaTaxTreatment(
            subNationalOverrides = CanadaSubNationalOverrides(
                overrides = provinces.associateWith { SubNationalTaxOverride(type = EXEMPT) },
            ),
        )
    }
}
