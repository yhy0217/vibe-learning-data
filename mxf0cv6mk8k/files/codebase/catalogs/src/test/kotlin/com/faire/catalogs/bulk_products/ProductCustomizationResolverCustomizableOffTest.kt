package com.faire.catalogs.bulk_products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductCustomizationResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.activeCustomizationsV2
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGRAVING_NAME = "Engraving text"
private const val COLOR_NAME = "Thread color"
private const val LOGO_NAME = "Logo file"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCustomizationResolverCustomizableOffTest {
    private val brandToken = Token.generate<BRAND>()
    private val usdCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = USA_GEOCONSTRAINT,
        additionalCharge = moneyOf(1_00L, "USD"),
    )

    private val resolver = ProductCustomizationResolver(
        stringTranslator = mockk<StringTranslator>(relaxed = true),
    )

    @Test
    fun `turning customization off on a new product ignores the filled groups`() {
        val productOrOptionData = customizationOffRow().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME) }
            updateCustomizationGroup(groupIndex = 1) {
                copy(name = COLOR_NAME, type = CustomizationFieldType.DROPDOWN, options = listOf("Red", "Blue"))
            }
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizations).isEmpty()
        assertThat(result.customizationsV2).isNull()
    }

    @Test
    fun `turning customization off deactivates the stored fields and drops the unmatched groups`() {
        val existingText = existingText()
        val productOrOptionData = customizationOffRow().apply {
            customizationGroups = CustomizationGroupData.groupsFor(exportedFields(existingText))
            updateCustomizationGroup(groupIndex = 1) { copy(name = LOGO_NAME, type = CustomizationFieldType.FILE) }
        }

        val result = resolver.resolve(productWith(existingText), productOrOptionData)

        assertThat(result.customizationsV2!!.additionalCharges).isEmpty()
        with(result.customizationsV2!!.customizations.single()) {
            assertThat(token).isEqualTo(existingText.token)
            assertThat(active).isFalse()
        }
    }

    private fun customizationOffRow(): ProductOrOptionData =
        ProductOrOptionData(brandToken = brandToken, hasCustomization = false)

    private fun productWith(vararg customizations: ProductCustomization): Product =
        Product(customizations = customizations.toList())

    private fun exportedFields(vararg customizations: ProductCustomization): List<ProductCustomizationV2> =
        productWith(*customizations).activeCustomizationsV2()!!.customizations

    private fun existingText(): ProductCustomization = ProductCustomization(
        token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
        type = CustomizationType.TEXT,
        fieldName = ENGRAVING_NAME,
        additionalCharges = listOf(usdCharge),
        active = true,
    )
}
