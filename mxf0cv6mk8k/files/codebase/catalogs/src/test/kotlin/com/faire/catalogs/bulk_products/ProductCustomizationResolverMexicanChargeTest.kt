package com.faire.catalogs.bulk_products

import com.faire.address.GeoConstraints.MEX_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.service.ProductCustomizationResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LEGACY_INSTRUCTIONS = "Name to engrave"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCustomizationResolverMexicanChargeTest {
    private val resolver = ProductCustomizationResolver(
        stringTranslator = mockk<StringTranslator>(relaxed = true),
    )

    @Test
    fun `includes a Mexican additional charge`() {
        val productOrOptionData = ProductOrOptionData(
            hasCustomization = true,
            customizationInstructions = LEGACY_INSTRUCTIONS,
            mexicanCustomizationCharge = moneyOf(5_00L, "MXN"),
        )

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.additionalCharges).containsExactly(
            ProductCustomizationAdditionalCharge(geoConstraint = MEX_GEOCONSTRAINT, additionalCharge = moneyOf(5_00L, "MXN")),
        )
    }
}
