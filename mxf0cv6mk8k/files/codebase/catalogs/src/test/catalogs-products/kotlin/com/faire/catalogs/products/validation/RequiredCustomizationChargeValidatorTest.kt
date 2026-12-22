package com.faire.catalogs.products.validation

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.products.validation.service.RequiredCustomizationChargeValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal class RequiredCustomizationChargeValidatorTest {
    private val nonZeroCharge = moneyOf(5_00L, USD)
    private val zeroUsaAdditionalCharge = ProductCustomizationAdditionalCharge(
        additionalCharge = moneyOf(0L, USD),
        geoConstraint = USA_GEOCONSTRAINT,
    )
    private val nonZeroUsaAdditionalCharge = ProductCustomizationAdditionalCharge(
        additionalCharge = nonZeroCharge,
        geoConstraint = USA_GEOCONSTRAINT,
    )

    @Test
    fun `v1 required active customization with a fee is a violation`() {
        val customization = ProductCustomization(
            active = true,
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isTrue()
    }

    @Test
    fun `v1 required customization with unset active and a fee is a violation`() {
        val customization = ProductCustomization(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isTrue()
    }

    @Test
    fun `v1 required inactive customization with a fee is not a violation`() {
        val customization = ProductCustomization(
            active = false,
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isFalse()
    }

    @Test
    fun `v1 optional customization with a fee is not a violation`() {
        val customization = ProductCustomization(
            active = true,
            required = false,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isFalse()
    }

    @Test
    fun `v1 required active customization with a zero fee is not a violation`() {
        val customization = ProductCustomization(
            active = true,
            required = true,
            additionalCharges = listOf(zeroUsaAdditionalCharge),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isFalse()
    }

    @Test
    fun `v1 required active customization with only the older additionalCharge is not a violation`() {
        val customization = ProductCustomization(
            active = true,
            required = true,
            additionalCharge = nonZeroCharge,
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)).isFalse()
    }

    @Test
    fun `v2 required write with an active field and a fee is a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true)),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isTrue()
    }

    @Test
    fun `v2 required write with an unset active field and a fee is a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2()),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isTrue()
    }

    @Test
    fun `v2 required write with all fields inactive is not a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = false)),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isFalse()
    }

    @Test
    fun `v2 optional write with a fee is not a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = false,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true)),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isFalse()
    }

    @Test
    fun `v2 required write with a zero fee is not a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(zeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true)),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isFalse()
    }

    @Test
    fun `v2 required write with only the read-only additionalCharge is not a violation`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharge = nonZeroCharge,
            customizations = listOf(ProductCustomizationV2(active = true)),
        )

        assertThat(RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2)).isFalse()
    }
}
