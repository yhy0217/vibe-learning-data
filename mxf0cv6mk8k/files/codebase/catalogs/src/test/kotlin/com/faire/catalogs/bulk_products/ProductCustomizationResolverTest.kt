package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductCustomizationResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.products.ProductCustomizationDefaults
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
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.xlsx.columns.EditablePriceColumn.Companion.BLANK
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGRAVING_NAME = "Engraving text"
private const val COLOR_NAME = "Thread color"
private const val LOGO_NAME = "Logo file"
private const val DEFAULT_FIELD_NAME = "Custom details"
private const val LEGACY_INSTRUCTIONS = "Name to engrave"
private const val NEW_INSTRUCTIONS = "Initials to engrave"
private const val RED = "Red"
private const val BLUE = "Blue"
private const val GREEN = "Green"
private const val SHEET_CHAR_LIMIT = 12
private const val GROUP_CHAR_LIMIT = 30
private const val EXISTING_CHAR_LIMIT = 50L
private const val STORED_DEFAULT_CHAR_LIMIT = 255L
private const val SHEET_MOQ = 6
private const val EXISTING_MOQ = 30L
private const val EDITED_MOQ = 9

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCustomizationResolverTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val brandToken = Token.generate<BRAND>()
    private val usdCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = USA_GEOCONSTRAINT,
        additionalCharge = moneyOf(1_00L, "USD"),
    )

    private val resolver = ProductCustomizationResolver(
        stringTranslator = stringTranslator,
    )

    init {
        every { stringTranslator.get(ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY) } returns DEFAULT_FIELD_NAME
    }

    @Test
    fun `keeps a disabled customization when one previously existed`() {
        val existingCustomization = existingText()
        val productOrOptionData = ProductOrOptionData(
            hasCustomization = false,
            customizationCharge = moneyOf(2_33L, "USD"),
        )

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.customizationsV2!!.additionalCharges.single().additionalCharge).isEqualTo(moneyOf(2_33L, "USD"))
        with(result.singleField()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(active).isFalse()
        }
    }

    @Test
    fun `returns nothing when there is no existing customization and the sheet does not enable one`() {
        val result = resolver.resolve(
            existingProduct = Product(),
            productOrOptionData = ProductOrOptionData(hasCustomization = false),
        )

        with(result) {
            assertThat(customizations).isEmpty()
            assertThat(customizationsV2).isNull()
        }
    }

    @Test
    fun `replaces additional charges with the ones on the sheet rather than merging them`() {
        val existingCustomization = existingText().copy(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(geoConstraint = USA_GEOCONSTRAINT, additionalCharge = moneyOf(1_23L, "USD")),
            ),
        )

        val result = resolver.resolve(productWith(existingCustomization), customizableRow())

        assertThat(result.customizationsV2!!.additionalCharges).containsExactly(usdCharge)
    }

    @Test
    fun `clears additional charges when the sheet has no charge for any currency`() {
        val existingCustomization = existingText()

        val result = resolver.resolve(productWith(existingCustomization), ProductOrOptionData(hasCustomization = false))

        assertThat(result.customizationsV2!!.additionalCharges).isEmpty()
    }

    @Test
    fun `blank charge cells on a new active customization default to zero for every charge column on the sheet`() {
        val productOrOptionData = customizableRow().apply {
            customizationCharge = BLANK
            canadianCustomizationCharge = BLANK
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME) }
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.additionalCharges).containsExactly(
            ProductCustomizationAdditionalCharge(geoConstraint = USA_GEOCONSTRAINT, additionalCharge = moneyOf(0L, "USD")),
            ProductCustomizationAdditionalCharge(geoConstraint = CAN_GEOCONSTRAINT, additionalCharge = moneyOf(0L, "CAD")),
        )
        assertThat(result.singleField().active).isTrue()
    }

    @Test
    fun `a blank charge cell on a product already storing a zero charge is not an edit`() {
        val existingCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
            .copy(additionalCharges = listOf(usdCharge.copy(additionalCharge = moneyOf(0L, "USD"))))
        val productOrOptionData = prefilledRow(existingCustomization).apply { customizationCharge = BLANK }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.customizationsV2).isEqualTo(ProductCustomizationsV2Converter.toV2(listOf(existingCustomization)))
    }

    @Test
    fun `blank charge cells with customization turned off do not default to zero`() {
        val existingCustomization = existingText(fieldName = ENGRAVING_NAME)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            hasCustomization = false
            customizationCharge = BLANK
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.customizationsV2!!.additionalCharges).isEmpty()
    }

    @Test
    fun `creates one field per filled group in sheet order with the product-level cells written once`() {
        val productOrOptionData = customizableRow(
            customizationInstructions = LEGACY_INSTRUCTIONS,
            customizationInputRequired = true,
            customizationMOQ = SHEET_MOQ,
        ).apply {
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME) }
            applyCustomizationGroupCharLimit(0, 20)
            updateCustomizationGroup(groupIndex = 1) {
                copy(name = COLOR_NAME, type = CustomizationFieldType.DROPDOWN, options = listOf(RED, BLUE))
            }
            updateCustomizationGroup(groupIndex = 2) { copy(name = LOGO_NAME, type = CustomizationFieldType.FILE) }
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        val customizationsV2 = result.customizationsV2!!
        result.assertEquivalentV1Customizations()
        with(customizationsV2) {
            assertThat(instructions).isEqualTo(LEGACY_INSTRUCTIONS)
            assertThat(required).isTrue()
            assertThat(minOrderQuantity).isEqualTo(SHEET_MOQ.toLong())
            assertThat(additionalCharges).containsExactly(usdCharge)
            assertThat(customizations).hasSize(3)
        }
        with(customizationsV2.customizations[0]) {
            assertThat(token).isNull()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(fieldName).isEqualTo(ENGRAVING_NAME)
            assertThat(retailerInputMaxChars).isEqualTo(20L)
            assertThat(allowedValues).isEmpty()
            assertThat(acceptedFileTypes).isEmpty()
        }
        with(customizationsV2.customizations[1]) {
            assertThat(type).isEqualTo(CustomizationType.LIST)
            assertThat(fieldName).isEqualTo(COLOR_NAME)
            assertThat(retailerInputMaxChars).isNull()
            assertThat(allowedValues.map { it.value_ }).containsExactly(RED, BLUE)
            assertThat(acceptedFileTypes).isEmpty()
        }
        with(customizationsV2.customizations[2]) {
            assertThat(type).isEqualTo(CustomizationType.IMAGE)
            assertThat(fieldName).isEqualTo(LOGO_NAME)
            assertThat(allowedValues).isEmpty()
            assertThat(acceptedFileTypes).containsExactly("png", "jpg", "pdf")
        }
        assertThat(customizationsV2.customizations).allSatisfy { assertThat(it.active).isTrue() }
    }

    @Test
    fun `legacy sheet under the group layout creates the first field as text with the default name`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            applyLegacyCustomizationInputLimit(SHEET_CHAR_LIMIT)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.customizationsV2!!.instructions).isEqualTo(LEGACY_INSTRUCTIONS)
        with(result.singleField()) {
            assertThat(token).isNull()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(fieldName).isEqualTo(DEFAULT_FIELD_NAME)
            assertThat(retailerInputMaxChars).isEqualTo(SHEET_CHAR_LIMIT.toLong())
        }
    }

    @Test
    fun `group one with only a character limit creates a text field with the default name`() {
        val productOrOptionData = customizableRow(customizationInstructions = LEGACY_INSTRUCTIONS).apply {
            applyCustomizationGroupCharLimit(groupIndex = 0, value = GROUP_CHAR_LIMIT)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        with(result.singleField()) {
            assertThat(token).isNull()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(fieldName).isEqualTo(DEFAULT_FIELD_NAME)
            assertThat(retailerInputMaxChars).isEqualTo(GROUP_CHAR_LIMIT.toLong())
            assertThat(active).isTrue()
        }
    }

    @Test
    fun `a customizable row without a name or instructions writes no customization`() {
        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = customizableRow())

        assertThat(result.customizationsV2).isNull()
    }

    @Test
    fun `group one char limit written on the sheet wins over the legacy column`() {
        val productOrOptionData = customizableRow().apply {
            applyLegacyCustomizationInputLimit(SHEET_CHAR_LIMIT)
            applyCustomizationGroupCharLimit(0, GROUP_CHAR_LIMIT)
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        assertThat(result.singleField().retailerInputMaxChars).isEqualTo(GROUP_CHAR_LIMIT.toLong())
    }

    @Test
    fun `legacy char limit written on the sheet wins over a pre-filled group one char limit`() {
        val existingCustomization = existingText(retailerInputMaxChars = EXISTING_CHAR_LIMIT)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            applyLegacyCustomizationInputLimit(SHEET_CHAR_LIMIT)
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.singleField().retailerInputMaxChars).isEqualTo(SHEET_CHAR_LIMIT.toLong())
    }

    @Test
    fun `updates pre-filled customizations in place and keeps unchanged allowed value tokens`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val redValue = allowedValue(RED)
        val blueValue = allowedValue(BLUE)
        val existingDropdown = existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            allowedValues = listOf(redValue, blueValue),
        )
        val productOrOptionData = prefilledRow(existingText, existingDropdown).apply {
            updateCustomizationGroup(groupIndex = 1) { copy(options = listOf(BLUE, GREEN)) }
        }

        val fields = resolver.resolve(productWith(existingText, existingDropdown), productOrOptionData).fields()

        assertThat(fields).hasSize(2)
        with(fields[0]) {
            assertThat(token).isEqualTo(existingText.token)
            assertThat(fieldName).isEqualTo(ENGRAVING_NAME)
            assertThat(active).isTrue()
        }
        with(fields[1]) {
            assertThat(token).isEqualTo(existingDropdown.token)
            assertThat(allowedValues).containsExactly(blueValue, ProductCustomizationAllowedValue(value_ = GREEN))
            assertThat(active).isTrue()
        }
    }

    @Test
    fun `a dropdown group with a blank options cell keeps the existing allowed values`() {
        val existingDropdown = existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            allowedValues = listOf(allowedValue(RED), allowedValue(BLUE)),
        )
        val productOrOptionData = prefilledRow(existingDropdown).apply {
            updateCustomizationGroup(groupIndex = 0) { copy(options = null) }
        }

        val result = resolver.resolve(productWith(existingDropdown), productOrOptionData)

        assertThat(result.singleField().allowedValues).isEqualTo(existingDropdown.allowedValues)
    }

    @Test
    fun `a blank required cell keeps the exported required flag`() {
        val requiredText = existingText(fieldName = ENGRAVING_NAME, required = true)
        val optionalFile = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME, required = false)
        val productOrOptionData = prefilledRow(requiredText, optionalFile).apply { customizationInputRequired = null }

        val result = resolver.resolve(productWith(requiredText, optionalFile), productOrOptionData)

        assertThat(result.customizationsV2!!.required).isTrue()
    }

    @Test
    fun `a blank required cell leaves required unset when the exported value is unset`() {
        val existingCustomization = existingText(fieldName = ENGRAVING_NAME, required = null)
        val productOrOptionData = prefilledRow(existingCustomization).apply { customizationInputRequired = null }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.customizationsV2!!.required).isNull()
    }

    @Test
    fun `deactivates active customizations that are no longer on the sheet after the resolved ones`() {
        val keptCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val removedCustomization = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)
        val inactiveCustomization = existingText(fieldName = COLOR_NAME).copy(active = false)
        val productOrOptionData = prefilledRow(keptCustomization, removedCustomization).apply {
            updateCustomizationGroup(groupIndex = 1) { CustomizationGroupData() }
        }

        val fields = resolver.resolve(
            existingProduct = productWith(inactiveCustomization, keptCustomization, removedCustomization),
            productOrOptionData = productOrOptionData,
        ).fields()

        assertThat(fields.map { it.token }).containsExactly(keptCustomization.token, removedCustomization.token)
        assertThat(fields[0].active).isTrue()
        with(fields[1]) {
            assertThat(active).isFalse()
            assertThat(fieldName).isEqualTo(LOGO_NAME)
        }
    }

    @Test
    fun `a new group without a type defaults to text`() {
        val productOrOptionData = customizableRow().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME) }
        }

        val result = resolver.resolve(existingProduct = Product(), productOrOptionData = productOrOptionData)

        with(result.singleField()) {
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(fieldName).isEqualTo(ENGRAVING_NAME)
        }
    }

    @Test
    fun `an instructions-only edit keeps the pre-filled text field name`() {
        val existingCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            customizationInstructions = NEW_INSTRUCTIONS
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        with(result.customizationsV2!!) {
            assertThat(instructions).isEqualTo(NEW_INSTRUCTIONS)
            assertThat(customizations.single().fieldName).isEqualTo(ENGRAVING_NAME)
        }
    }

    @Test
    fun `a legacy-only sheet updates the pre-filled customization in place`() {
        val existingCustomization = existingText(instructions = LEGACY_INSTRUCTIONS, retailerInputMaxChars = EXISTING_CHAR_LIMIT)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            customizationInstructions = NEW_INSTRUCTIONS
            applyLegacyCustomizationInputLimit(SHEET_CHAR_LIMIT)
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        assertThat(result.customizationsV2!!.instructions).isEqualTo(NEW_INSTRUCTIONS)
        with(result.singleField()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(active).isTrue()
            assertThat(retailerInputMaxChars).isEqualTo(SHEET_CHAR_LIMIT.toLong())
        }
    }

    @Test
    fun `clearing the first group's cells deactivates that customization and keeps the later ones`() {
        val firstCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val secondCustomization = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)
        val productOrOptionData = prefilledRow(firstCustomization, secondCustomization).apply {
            updateCustomizationGroup(groupIndex = 0) { CustomizationGroupData() }
        }

        val fields = resolver.resolve(productWith(firstCustomization, secondCustomization), productOrOptionData).fields()

        assertThat(fields.map { it.token }).containsExactly(secondCustomization.token, firstCustomization.token)
        assertThat(fields.map { it.active }).containsExactly(true, false)
    }

    @Test
    fun `clearing every group cell deactivates all pre-filled customizations`() {
        val firstCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val secondCustomization = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)
        val productOrOptionData = prefilledRow(firstCustomization, secondCustomization).apply {
            customizationGroups = CustomizationGroupData.emptyGroups()
        }

        val fields = resolver.resolve(productWith(firstCustomization, secondCustomization), productOrOptionData).fields()

        assertThat(fields.map { it.token }).containsExactly(firstCustomization.token, secondCustomization.token)
        assertThat(fields).allSatisfy { assertThat(it.active).isFalse() }
    }

    @Test
    fun `swapping two pre-filled groups keeps their tokens and returns them in sheet order`() {
        val firstCustomization = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val secondCustomization = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)
        val productOrOptionData = prefilledRow(firstCustomization, secondCustomization).apply {
            val firstGroup = customizationGroups[0]
            val secondGroup = customizationGroups[1]
            updateCustomizationGroup(groupIndex = 0) { secondGroup }
            updateCustomizationGroup(groupIndex = 1) { firstGroup }
        }

        val fields = resolver.resolve(productWith(firstCustomization, secondCustomization), productOrOptionData).fields()

        assertThat(fields.map { it.token }).containsExactly(secondCustomization.token, firstCustomization.token)
        assertThat(fields.map { it.fieldName }).containsExactly(LOGO_NAME, ENGRAVING_NAME)
        assertThat(fields).allSatisfy { assertThat(it.active).isTrue() }
    }

    @Test
    fun `renaming a group creates a new customization and deactivates the one it replaced`() {
        val existingCustomization = existingText(fieldName = LEGACY_INSTRUCTIONS, instructions = LEGACY_INSTRUCTIONS)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            customizationInstructions = NEW_INSTRUCTIONS
            updateCustomizationGroup(groupIndex = 0) { copy(name = ENGRAVING_NAME) }
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        val customizationsV2 = result.customizationsV2!!
        assertThat(customizationsV2.instructions).isEqualTo(NEW_INSTRUCTIONS)
        assertThat(customizationsV2.customizations).hasSize(2)
        with(customizationsV2.customizations[0]) {
            assertThat(token).isNull()
            assertThat(fieldName).isEqualTo(ENGRAVING_NAME)
            assertThat(active).isTrue()
        }
        with(customizationsV2.customizations[1]) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(fieldName).isEqualTo(LEGACY_INSTRUCTIONS)
            assertThat(active).isFalse()
        }
    }

    @Test
    fun `changing a group's type creates a new customization and deactivates the one it replaced`() {
        val existingCustomization = existingText(fieldName = COLOR_NAME, instructions = LEGACY_INSTRUCTIONS)
        val productOrOptionData = prefilledRow(existingCustomization).apply {
            updateCustomizationGroup(groupIndex = 0) {
                copy(type = CustomizationFieldType.DROPDOWN, options = listOf(RED, BLUE))
            }
        }

        val result = resolver.resolve(productWith(existingCustomization), productOrOptionData)

        val customizationsV2 = result.customizationsV2!!
        assertThat(customizationsV2.instructions).isEqualTo(LEGACY_INSTRUCTIONS)
        assertThat(customizationsV2.customizations).hasSize(2)
        with(customizationsV2.customizations[0]) {
            assertThat(token).isNull()
            assertThat(type).isEqualTo(CustomizationType.LIST)
            assertThat(fieldName).isEqualTo(COLOR_NAME)
            assertThat(allowedValues.map { it.value_ }).containsExactly(RED, BLUE)
            assertThat(active).isTrue()
        }
        with(customizationsV2.customizations[1]) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(active).isFalse()
        }
    }

    @Test
    fun `a group matches an existing customization with the same name and type at most once`() {
        val firstCustomization = existingText(fieldName = ENGRAVING_NAME)
        val duplicateCustomization = existingText(fieldName = ENGRAVING_NAME)
        val productOrOptionData = prefilledRow(firstCustomization, duplicateCustomization).apply {
            updateCustomizationGroup(groupIndex = 1) { CustomizationGroupData() }
        }

        val fields = resolver.resolve(productWith(firstCustomization, duplicateCustomization), productOrOptionData).fields()

        assertThat(fields.map { it.token }).containsExactly(firstCustomization.token, duplicateCustomization.token)
        assertThat(fields.map { it.active }).containsExactly(true, false)
    }

    @Test
    fun `an unchanged pre-filled product resolves to the exported V2 message`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME, required = true)
            .copy(minOrderQuantity = SHEET_MOQ.toLong())
        val existingDropdown = existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            minOrderQuantity = EXISTING_MOQ,
            retailerInputMaxChars = STORED_DEFAULT_CHAR_LIMIT,
            required = false,
            allowedValues = listOf(allowedValue(RED), allowedValue(BLUE)),
        )
        val existingFile = existingCustomization(
            type = CustomizationType.IMAGE,
            fieldName = LOGO_NAME,
            retailerInputMaxChars = STORED_DEFAULT_CHAR_LIMIT,
            acceptedFileTypes = listOf("pdf"),
        ).copy(minOrderQuantity = SHEET_MOQ.toLong(), required = true)
        val existingCustomizations = listOf(existingText, existingDropdown, existingFile)
        val productOrOptionData = prefilledRow(existingText, existingDropdown, existingFile)

        val result = resolver.resolve(productWith(existingText, existingDropdown, existingFile), productOrOptionData)

        with(result) {
            assertThat(customizationsV2).isEqualTo(ProductCustomizationsV2Converter.toV2(existingCustomizations))
            assertEquivalentV1Customizations()
        }
    }

    @Test
    fun `product-level cells exported from the first active customization are not edits when the first stored one is inactive`() {
        val deactivatedText = existingText(fieldName = LOGO_NAME, required = false)
            .copy(active = false, additionalCharges = listOf(usdCharge.copy(additionalCharge = moneyOf(0L, "USD"))))
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME, required = true)
            .copy(minOrderQuantity = SHEET_MOQ.toLong())
        val existingDropdown = existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            minOrderQuantity = EXISTING_MOQ,
            retailerInputMaxChars = STORED_DEFAULT_CHAR_LIMIT,
            required = false,
            allowedValues = listOf(allowedValue(RED)),
        )
        val productOrOptionData = prefilledRow(deactivatedText, existingText, existingDropdown)

        val result = resolver.resolve(productWith(deactivatedText, existingText, existingDropdown), productOrOptionData)

        assertThat(result.customizationsV2)
            .isEqualTo(ProductCustomizationsV2Converter.toV2(listOf(existingText, existingDropdown)))
    }

    @Test
    fun `product-level cells exported from customizationsV2 are kept when it diverges from the legacy fields`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = LEGACY_INSTRUCTIONS, required = false)
            .copy(additionalCharges = listOf(usdCharge.copy(additionalCharge = moneyOf(0L, "USD"))), minOrderQuantity = EXISTING_MOQ)
        val existingProduct = productWith(existingText).copy(
            customizationsV2 = ProductCustomizationsV2(
                additionalCharges = listOf(usdCharge),
                required = true,
                minOrderQuantity = SHEET_MOQ.toLong(),
                instructions = ENGRAVING_NAME,
                customizations = listOf(
                    ProductCustomizationV2(token = existingText.token, active = true, type = CustomizationType.TEXT, fieldName = ENGRAVING_NAME),
                ),
            ),
        )

        val result = resolver.resolve(existingProduct, prefilledRow(existingProduct))

        assertThat(result.customizationsV2).isEqualTo(
            existingProduct.customizationsV2!!.copy(
                customizations = ProductCustomizationsV2Converter.toV2(listOf(existingText))!!.customizations,
            ),
        )
    }

    @Test
    fun `an unchanged re-import matches groups against the customizationsV2 fields rather than the legacy field names`() {
        val existingText = existingText(fieldName = LEGACY_INSTRUCTIONS, instructions = ENGRAVING_NAME)
        val existingProduct = productWith(existingText).copy(
            customizationsV2 = ProductCustomizationsV2(
                additionalCharges = listOf(usdCharge),
                instructions = ENGRAVING_NAME,
                customizations = listOf(
                    ProductCustomizationV2(token = existingText.token, active = true, type = CustomizationType.TEXT, fieldName = ENGRAVING_NAME),
                ),
            ),
        )

        val result = resolver.resolve(existingProduct, prefilledRow(existingProduct))

        with(result.singleField()) {
            assertThat(token).isEqualTo(existingText.token)
            assertThat(fieldName).isEqualTo(ENGRAVING_NAME)
            assertThat(active).isTrue()
        }
    }

    @Test
    fun `a customizationsV2 field without a legacy counterpart is still an existing field on re-import`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME)
        val v2OnlyToken = Token.generate<PRODUCT_CUSTOMIZATION>().id
        val existingProduct = productWith(existingText).copy(
            customizationsV2 = ProductCustomizationsV2(
                additionalCharges = listOf(usdCharge),
                instructions = ENGRAVING_NAME,
                customizations = listOf(
                    ProductCustomizationV2(token = existingText.token, active = true, type = CustomizationType.TEXT, fieldName = ENGRAVING_NAME),
                    ProductCustomizationV2(token = v2OnlyToken, active = true, type = CustomizationType.IMAGE, fieldName = LOGO_NAME),
                ),
            ),
        )

        val fields = resolver.resolve(existingProduct, prefilledRow(existingProduct)).fields()

        assertThat(fields.map { it.token }).containsExactly(existingText.token, v2OnlyToken)
        assertThat(fields).allSatisfy { assertThat(it.active).isTrue() }
    }

    @Test
    fun `edited product-level cells are written once on the V2 message`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME, required = true)
            .copy(minOrderQuantity = EXISTING_MOQ)
        val existingDropdown = existingCustomization(
            type = CustomizationType.LIST,
            fieldName = COLOR_NAME,
            minOrderQuantity = SHEET_MOQ.toLong(),
            required = false,
            allowedValues = listOf(allowedValue(RED)),
        )
        val editedCharge = moneyOf(2_50L, "USD")
        val productOrOptionData = prefilledRow(existingText, existingDropdown).apply {
            customizationCharge = editedCharge
            customizationInputRequired = false
            customizationMOQ = EDITED_MOQ
        }

        val result = resolver.resolve(productWith(existingText, existingDropdown), productOrOptionData)

        with(result.customizationsV2!!) {
            assertThat(additionalCharges.single().additionalCharge).isEqualTo(editedCharge)
            assertThat(required).isFalse()
            assertThat(minOrderQuantity).isEqualTo(EDITED_MOQ.toLong())
            assertThat(customizations.map { it.token }).containsExactly(existingText.token, existingDropdown.token)
        }
    }

    @Test
    fun `a new group shares the exported product-level cells with the pre-filled fields`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME, instructions = ENGRAVING_NAME, required = true)
            .copy(minOrderQuantity = EXISTING_MOQ)
        val productOrOptionData = prefilledRow(existingText).apply {
            updateCustomizationGroup(groupIndex = 1) { copy(name = LOGO_NAME, type = CustomizationFieldType.FILE) }
        }

        val result = resolver.resolve(productWith(existingText), productOrOptionData)

        with(result.customizationsV2!!) {
            assertThat(additionalCharges).containsExactly(usdCharge)
            assertThat(required).isTrue()
            assertThat(minOrderQuantity).isEqualTo(EXISTING_MOQ)
            assertThat(customizations.map { it.token }).containsExactly(existingText.token, null)
        }
    }

    @Test
    fun `a pre-filled file customization keeps its stored accepted file types`() {
        val existingFile = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)

        val result = resolver.resolve(productWith(existingFile), prefilledRow(existingFile))

        assertThat(result.singleField().acceptedFileTypes).isEmpty()
    }

    @Test
    fun `turning customization off deactivates every pre-filled customization`() {
        val existingText = existingText(fieldName = ENGRAVING_NAME)
        val existingFile = existingCustomization(type = CustomizationType.IMAGE, fieldName = LOGO_NAME)
        val productOrOptionData = prefilledRow(existingText, existingFile).apply { hasCustomization = false }

        val fields = resolver.resolve(productWith(existingText, existingFile), productOrOptionData).fields()

        assertThat(fields.map { it.token }).containsExactly(existingText.token, existingFile.token)
        assertThat(fields).allSatisfy { assertThat(it.active).isFalse() }
    }

    private fun customizableRow(
        customizationInstructions: String? = null,
        customizationInputRequired: Boolean? = null,
        customizationInputLimit: Int? = null,
        customizationMOQ: Int? = null,
    ): ProductOrOptionData = ProductOrOptionData(
        brandToken = brandToken,
        hasCustomization = true,
        customizationInstructions = customizationInstructions,
        customizationInputRequired = customizationInputRequired,
        customizationInputLimit = customizationInputLimit,
        customizationMOQ = customizationMOQ,
        customizationCharge = usdCharge.additionalCharge,
    )

    private fun productWith(vararg customizations: ProductCustomization): Product =
        Product(customizations = customizations.toList())

    private fun prefilledRow(vararg existingCustomizations: ProductCustomization): ProductOrOptionData =
        prefilledRow(productWith(*existingCustomizations))

    private fun prefilledRow(existingProduct: Product): ProductOrOptionData {
        val exported = existingProduct.activeCustomizationsV2()!!
        return customizableRow(
            customizationInstructions = exported.instructions,
            customizationInputRequired = exported.required,
            customizationInputLimit = exported.customizations.first().retailerInputMaxChars?.toInt(),
            customizationMOQ = exported.minOrderQuantity?.toInt(),
        ).apply {
            customizationCharge = exported.findCharge(Country.USA)
            canadianCustomizationCharge = exported.findCharge(Country.CAN)
            ukCustomizationCharge = exported.findCharge(Country.GBR)
            euCustomizationCharge = exported.findCharge(CountryGroup.EUROPEAN_UNION)
            australianCustomizationCharge = exported.findCharge(Country.AUS)
            customizationGroups = CustomizationGroupData.groupsFor(exported.customizations)
        }
    }

    private fun existingText(
        fieldName: String? = null,
        instructions: String? = null,
        minOrderQuantity: Long? = null,
        retailerInputMaxChars: Long? = null,
        required: Boolean? = null,
    ): ProductCustomization = existingCustomization(
        type = CustomizationType.TEXT,
        fieldName = fieldName,
        instructions = instructions,
        minOrderQuantity = minOrderQuantity,
        retailerInputMaxChars = retailerInputMaxChars,
        required = required,
    )

    private fun existingCustomization(
        type: CustomizationType,
        fieldName: String? = null,
        instructions: String? = null,
        minOrderQuantity: Long? = null,
        retailerInputMaxChars: Long? = null,
        required: Boolean? = null,
        allowedValues: List<ProductCustomizationAllowedValue> = listOf(),
        acceptedFileTypes: List<String> = listOf(),
    ): ProductCustomization = ProductCustomization(
        token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
        type = type,
        fieldName = fieldName,
        instructions = instructions,
        minOrderQuantity = minOrderQuantity,
        retailerInputMaxChars = retailerInputMaxChars,
        required = required,
        allowedValues = allowedValues,
        acceptedFileTypes = acceptedFileTypes,
        additionalCharges = listOf(usdCharge),
        active = true,
    )

    private fun allowedValue(value: String): ProductCustomizationAllowedValue = ProductCustomizationAllowedValue(
        token = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
        value_ = value,
    )
}

private fun ProductCustomizationResolver.ResolvedCustomizations.assertEquivalentV1Customizations() {
    val customizationsV2 = customizationsV2!!
    assertThat(customizations).isEqualTo(ProductCustomizationsV2Converter.v2ToV1(customizationsV2))
}

private fun ProductCustomizationResolver.ResolvedCustomizations.fields(): List<ProductCustomizationV2> =
    customizationsV2!!.customizations

private fun ProductCustomizationResolver.ResolvedCustomizations.singleField(): ProductCustomizationV2 = fields().single()
