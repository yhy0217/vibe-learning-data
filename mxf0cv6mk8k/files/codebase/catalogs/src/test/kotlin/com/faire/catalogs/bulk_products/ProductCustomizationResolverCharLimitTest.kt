package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.ProductCustomizationResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGRAVING_NAME = "Engraving text"
private const val COLOR_NAME = "Thread color"
private const val EXISTING_CHAR_LIMIT = 50L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCustomizationResolverCharLimitTest {
    private val brandToken = Token.generate<BRAND>()

    private val resolver = ProductCustomizationResolver(
        stringTranslator = mockk<StringTranslator>(relaxed = true),
    )

    @Test
    fun `a new text group with a blank character limit defaults to the maximum character limit`() {
        val productOrOptionData = customizableRow().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME, type = CustomizationFieldType.TEXT) }
            updateCustomizationGroup(groupIndex = 1) { copy(name = COLOR_NAME) }
        }

        val fields = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)
            .customizationsV2!!
            .customizations

        assertThat(fields.map { it.token }).containsExactly(null, null)
        assertThat(fields.map { it.retailerInputMaxChars })
            .containsExactly(CUSTOMIZATION_CHAR_LIMIT_MAX.toLong(), CUSTOMIZATION_CHAR_LIMIT_MAX.toLong())
    }

    @Test
    fun `an existing text group with a blank character limit keeps the stored character limit`() {
        val existingCustomization = ProductCustomization(
            token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
            type = CustomizationType.TEXT,
            fieldName = ENGRAVING_NAME,
            retailerInputMaxChars = EXISTING_CHAR_LIMIT,
            active = true,
        )
        val productOrOptionData = customizableRow().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME, type = CustomizationFieldType.TEXT) }
        }

        val result = resolver.resolve(Product(customizations = listOf(existingCustomization)), productOrOptionData)

        with(result.customizationsV2!!.customizations.single()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(retailerInputMaxChars).isEqualTo(EXISTING_CHAR_LIMIT)
        }
    }

    private fun customizableRow(): ProductOrOptionData = ProductOrOptionData(
        brandToken = brandToken,
        hasCustomization = true,
        customizationCharge = moneyOf(1_00L, "USD"),
    )
}
