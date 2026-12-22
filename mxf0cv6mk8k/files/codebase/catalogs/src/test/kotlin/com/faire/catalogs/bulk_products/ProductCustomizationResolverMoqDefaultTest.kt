package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductCustomizationResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.activeCustomizationsV2
import com.faire.core.protos.findCharge
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGRAVING_NAME = "Engraving text"
private const val COLOR_NAME = "Thread color"
private const val LEGACY_INSTRUCTIONS = "Name to engrave"
private const val EXISTING_MOQ = 30L
private const val PRODUCT_MOQ = 24

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCustomizationResolverMoqDefaultTest {
    private val brandToken = Token.generate<BRAND>()
    private val usdCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = USA_GEOCONSTRAINT,
        additionalCharge = moneyOf(1_00L, "USD"),
    )

    private val resolver = ProductCustomizationResolver(
        stringTranslator = mockk<StringTranslator>(relaxed = true),
    )

    @Test
    fun `a blank customization minimum order quantity defaults to the row's minimum order quantity`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            minOrderQuantity = PRODUCT_MOQ
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(PRODUCT_MOQ.toLong())
    }

    @Test
    fun `a blank required customization minimum order quantity on an open sizing row defaults to zero`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            minOrderQuantity = PRODUCT_MOQ
            customizationInputRequired = true
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(0L)
    }

    @Test
    fun `a blank optional customization minimum order quantity on an open sizing row defaults to the per-style one`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            minOrderQuantity = PRODUCT_MOQ
            customizationInputRequired = false
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(PRODUCT_MOQ.toLong())
    }

    @Test
    fun `a required customization minimum order quantity matching the per-style one on an open sizing row is stored as zero`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            minOrderQuantity = PRODUCT_MOQ
            customizationMOQ = PRODUCT_MOQ
            customizationInputRequired = true
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(0L)
    }

    @Test
    fun `an optional customization minimum order quantity matching the per-style one on an open sizing row is kept`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            minOrderQuantity = PRODUCT_MOQ
            customizationMOQ = PRODUCT_MOQ
            customizationInputRequired = false
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(PRODUCT_MOQ.toLong())
    }

    @Test
    fun `a blank minimum order quantity resets a stored required customization on an open pack row to zero`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, minOrderQuantity = EXISTING_MOQ, required = true)
        val storedProduct = productWith(existingText).copy(
            minOrderQuantity = 0L,
            perStyleMinOrderQuantity = PRODUCT_MOQ.toLong(),
        )
        val productOrOptionData = prefilledRow(storedProduct).apply {
            customizationMOQ = null
            customizationInputRequired = null
            minOrderQuantity = PRODUCT_MOQ
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK
            existingProduct = storedProduct
        }

        val result = resolver.resolve(storedProduct, productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(0L)
    }

    @Test
    fun `a blank customization minimum order quantity falls back to the existing product's minimum order quantity`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, minOrderQuantity = EXISTING_MOQ)
        val storedProduct = productWith(existingText).copy(minOrderQuantity = PRODUCT_MOQ.toLong())
        val productOrOptionData = prefilledRow(storedProduct).apply {
            customizationMOQ = null
            existingProduct = storedProduct
        }

        val result = resolver.resolve(storedProduct, productOrOptionData)

        assertThat(result.customizationsV2!!.minOrderQuantity).isEqualTo(PRODUCT_MOQ.toLong())
    }

    @Test
    fun `a blank customization minimum order quantity is not an edit when the product one matches the exported value`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, minOrderQuantity = EXISTING_MOQ, required = false)
        val existingDropdown = existingDropdown(minOrderQuantity = EXISTING_MOQ, required = false)
        val productOrOptionData = prefilledRow(productWith(existingText, existingDropdown)).apply {
            customizationMOQ = null
            minOrderQuantity = EXISTING_MOQ.toInt()
        }

        val result = resolver.resolve(productWith(existingText, existingDropdown), productOrOptionData)

        assertThat(result.customizationsV2)
            .isEqualTo(ProductCustomizationsV2Converter.toV2(listOf(existingText, existingDropdown)))
    }

    private fun customizableRow(customizationInstructions: String? = null): ProductOrOptionData = ProductOrOptionData(
        brandToken = brandToken,
        hasCustomization = true,
        customizationInstructions = customizationInstructions,
        customizationCharge = usdCharge.additionalCharge,
    )

    private fun productWith(vararg customizations: ProductCustomization): Product =
        Product(customizations = customizations.toList())

    private fun prefilledRow(existingProduct: Product): ProductOrOptionData {
        val exported = existingProduct.activeCustomizationsV2()!!
        return customizableRow(customizationInstructions = exported.instructions).apply {
            customizationInputRequired = exported.required
            customizationMOQ = exported.minOrderQuantity?.toInt()
            customizationCharge = exported.findCharge(Country.USA)
            customizationGroups = CustomizationGroupData.groupsFor(exported.customizations)
        }
    }

    private fun existingText(
        fieldName: String? = null,
        instructions: String? = null,
        minOrderQuantity: Long,
        required: Boolean? = null,
    ): ProductCustomization = existingCustomization(
        type = CustomizationType.TEXT,
        fieldName = fieldName,
        instructions = instructions,
        minOrderQuantity = minOrderQuantity,
        required = required,
    )

    private fun existingDropdown(minOrderQuantity: Long, required: Boolean? = null): ProductCustomization =
        existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            minOrderQuantity = minOrderQuantity,
            required = required,
            allowedValues = listOf(
                ProductCustomizationAllowedValue(
                    token = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
                    value_ = "Red",
                ),
            ),
        )

    private fun existingCustomization(
        type: CustomizationType,
        fieldName: String?,
        instructions: String? = null,
        minOrderQuantity: Long,
        required: Boolean?,
        allowedValues: List<ProductCustomizationAllowedValue> = listOf(),
    ): ProductCustomization = ProductCustomization(
        token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
        type = type,
        fieldName = fieldName,
        instructions = instructions,
        minOrderQuantity = minOrderQuantity,
        required = required,
        allowedValues = allowedValues,
        additionalCharges = listOf(usdCharge),
        active = true,
    )
}
