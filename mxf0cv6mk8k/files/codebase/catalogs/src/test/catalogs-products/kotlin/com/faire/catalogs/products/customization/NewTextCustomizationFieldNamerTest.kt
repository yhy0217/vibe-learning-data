package com.faire.catalogs.products.customization

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.catalogs.products.customization.service.NewTextCustomizationFieldNamer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.product.BrandProductUpdate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val DEFAULT_FIELD_NAME = "Custom details"
private const val SHORT_INSTRUCTIONS = "Engraving text"

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class NewTextCustomizationFieldNamerTest {
    private val brandToken = Token.generate<BRAND>()
    private val stringTranslator: StringTranslator = mockk()
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk()
    private val namer = NewTextCustomizationFieldNamer(stringTranslator, brandCatalogLocaleKeyProvider)

    init {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken) } returns LocaleKey.FRENCH
        every { stringTranslator.get(LocaleKey.FRENCH, ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY) } returns
            DEFAULT_FIELD_NAME
    }

    @Test
    fun `short instructions become field name and instructions are cleared`() {
        val named = namer.nameNewTextFields(newUnnamedTextProduct(SHORT_INSTRUCTIONS))
        assertThat(named.customizations.single())
            .extracting({ it.fieldName }, { it.instructions })
            .containsExactly(SHORT_INSTRUCTIONS, "")
    }

    @Test
    fun `long instructions use default field name and keep instructions`() {
        val longInstructions = "a".repeat(40)
        val named = namer.nameNewTextFields(newUnnamedTextProduct(longInstructions))
        assertThat(named.customizations.single())
            .extracting({ it.fieldName }, { it.instructions })
            .containsExactly(DEFAULT_FIELD_NAME, longInstructions)
    }

    @Test
    fun `existing field with null field name is untouched`() {
        val customization = newTextCustomization(token = "pc_existing", instructions = SHORT_INSTRUCTIONS)
        val named = namer.nameNewTextFields(update(customizations = listOf(customization)))
        assertThat(named.customizations.single()).isEqualTo(customization)
    }

    @Test
    fun `v2 new unnamed text uses default field name and keeps product instructions`() {
        val productInstructions = "Helper text for buyers"
        val named = namer.nameNewTextFields(
            update(
                customizationsV2 = ProductCustomizationsV2(
                    instructions = productInstructions,
                    customizations = listOf(ProductCustomizationV2(type = CustomizationType.TEXT, active = true)),
                ),
            ),
        )
        val customizationsV2 = named.customizationsV2!!
        assertThat(customizationsV2.customizations.single().fieldName).isEqualTo(DEFAULT_FIELD_NAME)
        assertThat(customizationsV2.instructions).isEqualTo(productInstructions)
    }

    @Test
    fun `v1 and v2 unnamed new text fields are named independently`() {
        val named = namer.nameNewTextFields(
            update(
                customizations = listOf(newTextCustomization(instructions = SHORT_INSTRUCTIONS)),
                customizationsV2 = ProductCustomizationsV2(
                    customizations = listOf(ProductCustomizationV2(type = CustomizationType.TEXT, active = true)),
                ),
            ),
        )
        assertThat(named.customizations.single())
            .extracting({ it.fieldName }, { it.instructions })
            .containsExactly(SHORT_INSTRUCTIONS, "")
        assertThat(named.customizationsV2!!.customizations.single().fieldName).isEqualTo(DEFAULT_FIELD_NAME)
    }

    private fun newUnnamedTextProduct(instructions: String): BrandProductUpdate {
        return update(customizations = listOf(newTextCustomization(instructions = instructions)))
    }

    private fun newTextCustomization(token: String? = null, instructions: String): ProductCustomization {
        return ProductCustomization(
            token = token,
            type = CustomizationType.TEXT,
            instructions = instructions,
            additionalCharges = listOf(ProductCustomizationAdditionalCharge()),
        )
    }

    private fun update(
        customizations: List<ProductCustomization> = listOf(),
        customizationsV2: ProductCustomizationsV2? = null,
    ): BrandProductUpdate = BrandProductUpdate(
        brandToken = brandToken.id,
        customizations = customizations,
        customizationsV2 = customizationsV2,
    )
}
