package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.text.Typography.nbsp

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostTaxIdNormalizerTest {

    @Test
    fun `Swiss MWST VAT loses only its suffix after normalization`() {
        assertThat(listOf("CHE419095453MWST", "CHE-419.095.453 MWST", "\u202CCHE 419095453 MWST\u202C"))
            .allSatisfy { rawVat ->
                assertThat(EasyPostTaxIdNormalizer.normalizeSwissVat(rawVat, countryAlpha2 = "CH"))
                    .isEqualTo("CHE419095453")
            }
    }

    @Test
    fun `other Swiss VAT shapes retain their original value`() {
        assertThat(
            listOf(
                "CHE-419.095.453 TVA",
                "CHE-419.095.453 IVA",
                "CHE419095453",
                "CHE41909545MWST",
                "CHE4190954530MWST",
                "CHE41909545AMWST",
                "FR419095453MWST",
                "CHE419095453MWSTX",
                "che419095453mwst",
                "+++",
            ),
        ).allSatisfy { rawVat ->
            assertThat(EasyPostTaxIdNormalizer.normalizeSwissVat(rawVat, countryAlpha2 = "CH")).isEqualTo(rawVat)
        }
        assertThat(EasyPostTaxIdNormalizer.normalizeSwissVat(raw = null, countryAlpha2 = "CH")).isNull()
    }

    @Test
    fun `Swiss shaped VAT from other countries retains its original value`() {
        assertThat(listOf("DE", "FR", "GB")).allSatisfy { countryAlpha2 ->
            assertThat(EasyPostTaxIdNormalizer.normalizeSwissVat("CHE-419.095.453 MWST", countryAlpha2 = countryAlpha2))
                .isEqualTo("CHE-419.095.453 MWST")
        }
    }

    @Test
    fun `normalize strips spaces symbols and unicode after ascii normalization`() {
        assertThat(
            EasyPostTaxIdNormalizer.normalizeForEasyPostTaxIdentifier(
                "\u202CFR 02 ${nbsp}832023931 00013+*$nbsp\u202C",
            ),
        ).isEqualTo("FR0283202393100013")
    }

    @Test
    fun `normalize returns null for empty after stripping`() {
        assertThat(EasyPostTaxIdNormalizer.normalizeForEasyPostTaxIdentifier("+++***")).isNull()
    }

    @Test
    fun `normalize returns null for null`() {
        assertThat(EasyPostTaxIdNormalizer.normalizeForEasyPostTaxIdentifier(null)).isNull()
    }
}
