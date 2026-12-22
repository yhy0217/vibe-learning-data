package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_REQUIRED
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_OPTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_2_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.CustomizationColumnLabels
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.DROPDOWN
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.FILE
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.TEXT
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting
import com.faire.catalogs.bulk_products.validators.service.CustomizationFieldsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.CustomizationFieldsSettings
import com.faire.product.CustomizationFieldsSettings.MAX_ACTIVE_CUSTOMIZATION_FIELDS
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICES
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICE_CHARS
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_TOO_LONG
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_CHAR_LIMIT_NOT_ALLOWED
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_DUPLICATE_NAMES
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_LEAD_TIME_REQUIRES_FIELDS
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_NAME_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_OPTIONS_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_OPTIONS_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_OPTIONS_NOT_ALLOWED
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_REQUIRED_MOQ_MISMATCH
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_REQUIRED_WITH_CHARGE
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_TOO_MANY_FIELDS
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_CUSTOMIZATION_LEGACY_CONFLICT
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.NOTE_CUSTOMIZATION_NATIVE_APP_UNSUPPORTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.settings.FakeSettings
import com.faire.xlsx.columns.EditablePriceColumn
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGRAVING = "Engraving text"
private const val LOGO = "Logo file"
private const val COLOR = "Color"
private const val INSTRUCTIONS = "Engrave initials"
private const val CHAR_LIMIT = 12
private const val OTHER_CHAR_LIMIT = 40
private const val LEGACY_CHAR_LIMIT = 1024
private val LONG_NAME = "Engraving text ".repeat(5).trim()
private const val USD = "USD"
private val COLORS = listOf("Gold", "Silver")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomizationFieldsValidatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val stringTranslator = FakeEnglishStringTranslator()
    private val settings = FakeSettings.create(
        definitions = setOf(CustomizationFieldsSettings, CatalogsBulkProductsSetting),
    )
    private val validator = CustomizationFieldsValidator(
        stringTranslator = stringTranslator,
        settings = settings,
        labels = CustomizationColumnLabels(stringTranslator),
    )
    private val logger = RecordingImportLogger()

    @Test
    fun `ignores customization groups when the product is not customizable`() {
        val data = customizable(CustomizationGroupData(type = DROPDOWN)).apply { hasCustomization = false }

        assertAccepted(data)
    }

    @Test
    fun `accepts a fully populated set of valid customizations`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, charLimit = CUSTOMIZATION_CHAR_LIMIT_MAX),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
            CustomizationGroupData(name = LOGO, type = FILE),
            customLeadTimeRange = CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS,
            instructions = INSTRUCTIONS,
        )

        assertAccepted(data, expectWarning = true)
    }

    @Test
    fun `accepts a filled group that follows an empty one`() {
        val data = customizable(
            CustomizationGroupData(),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
        )

        assertAccepted(data, expectWarning = true)
    }

    @Test
    fun `requires at least one custom field on a customizable product`() {
        with(assertRejected(customizable())) {
            assertThat(code).isEqualTo(GROUP_REQUIRED_MISSING)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_NAME.name)
            assertThat(englishMessage).isEqualTo(
                "Customizable is set to Yes, but this product has no custom fields. " +
                    "Fill in Custom Field 1 Name, or set Customizable to No.",
            )
        }
    }

    @Test
    fun `requires a name on every group after the first`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CHAR_LIMIT),
            CustomizationGroupData(charLimit = CHAR_LIMIT),
            instructions = INSTRUCTIONS,
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_NAME_MISSING)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_2_NAME.name)
            assertThat(englishMessage).isEqualTo("This custom field needs a name. Add one in Custom Field 2 Name. Retailers see this name when they order.")
        }
    }

    @Test
    fun `requires a name on a dropdown customization in group one`() {
        assertGroupOneNameMissing(customizable(CustomizationGroupData(type = DROPDOWN, options = COLORS)))
    }

    @Test
    fun `requires a name on a file customization in group one`() {
        assertGroupOneNameMissing(customizable(CustomizationGroupData(type = FILE)))
    }

    @Test
    fun `requires a name on a text customization in group one when the product has no instructions`() {
        assertGroupOneNameMissing(customizable(CustomizationGroupData(charLimit = CHAR_LIMIT)))
    }

    @Test
    fun `requires a name on a text customization in group one even when the product has instructions`() {
        assertGroupOneNameMissing(
            customizable(CustomizationGroupData(charLimit = CHAR_LIMIT), instructions = INSTRUCTIONS),
        )
    }

    @Test
    fun `requires a name in group one when only the legacy instructions are filled`() {
        assertGroupOneNameMissing(customizable(instructions = INSTRUCTIONS))
    }

    @Test
    fun `requires a name in group one when only the legacy char limit is filled`() {
        val data = customizable()
        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)

        assertGroupOneNameMissing(data)
    }

    @Test
    fun `rejects a customization name longer than the backend allows`() {
        val data = customizable(CustomizationGroupData(name = "N".repeat(CUSTOMIZATION_FIELD_NAME_MAX_LENGTH + 1)))

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CELL_TOO_LONG)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_NAME.name)
            assertThat(englishMessage).isEqualTo(
                "This custom field name is too long. Shorten Custom Field 1 Name to 70 characters or fewer.",
            )
        }
    }

    @Test
    fun `accepts a customization name at the backend maximum length`() {
        assertAccepted(customizable(CustomizationGroupData(name = "N".repeat(CUSTOMIZATION_FIELD_NAME_MAX_LENGTH))))
    }

    @Test
    fun `accepts an existing customization that keeps a stored name longer than the maximum`() {
        val data = customizable(
            CustomizationGroupData(name = LONG_NAME, type = TEXT, charLimit = CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField(LONG_NAME, CHAR_LIMIT)) }

        assertAccepted(data)
    }

    @Test
    fun `rejects a stored name longer than the maximum when the customization changes type`() {
        val data = customizable(CustomizationGroupData(name = LONG_NAME, type = FILE)).apply {
            existingProduct = storedProduct(storedTextField(LONG_NAME, CHAR_LIMIT))
        }

        assertThat(assertRejected(data).code).isEqualTo(CELL_TOO_LONG)
    }

    @Test
    fun `rejects a name longer than the maximum that is only stored on an inactive customization`() {
        val data = customizable(
            CustomizationGroupData(name = LONG_NAME, type = TEXT, charLimit = CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField(LONG_NAME, CHAR_LIMIT).copy(active = false)) }

        assertThat(assertRejected(data).code).isEqualTo(CELL_TOO_LONG)
    }

    @Test
    fun `rejects a name longer than the maximum that differs from the stored one`() {
        val data = customizable(
            CustomizationGroupData(name = LONG_NAME, type = TEXT, charLimit = CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField("$LONG_NAME!", CHAR_LIMIT)) }

        assertThat(assertRejected(data).code).isEqualTo(CELL_TOO_LONG)
    }

    @Test
    fun `rejects a legacy char limit outside the backend range`() {
        val data = customizable(CustomizationGroupData(name = ENGRAVING), instructions = INSTRUCTIONS)
        data.applyLegacyCustomizationInputLimit(0)

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_INPUT_LIMIT.name)
            assertThat(englishMessage).isEqualTo(
                "Enter a whole number from 1 to 1000 in Customization Input Character Limit.",
            )
        }
    }

    @Test
    fun `requires options on a dropdown customization`() {
        with(assertRejected(customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN)))) {
            assertThat(code).isEqualTo(CUSTOMIZATION_OPTIONS_MISSING)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_OPTIONS.name)
            assertThat(englishMessage).isEqualTo(
                "List of options custom fields need choices. Add them in Custom Field 1 Options, separated by commas (for example: Gold, " +
                    "Silver, Rose Gold).",
            )
        }
    }

    @Test
    fun `rejects options on a customization that is not a dropdown`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, options = COLORS),
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_OPTIONS_NOT_ALLOWED)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_OPTIONS.name)
        }
    }

    @Test
    fun `rejects a char limit on a customization that is not text`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CHAR_LIMIT),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS, charLimit = CHAR_LIMIT),
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_NOT_ALLOWED)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_2_CHARACTER_LIMIT.name)
            assertThat(englishMessage).isEqualTo(
                "Custom Field 2 Character Limit only applies to Text input custom fields. Clear this cell, or change the field’s type to " +
                    "Text input.",
            )
        }
    }

    @Test
    fun `rejects a text char limit outside the backend range`() {
        val data = customizable(CustomizationGroupData(name = ENGRAVING, charLimit = 0), instructions = INSTRUCTIONS)

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_CHARACTER_LIMIT.name)
            assertThat(englishMessage).isEqualTo("Enter a whole number from 1 to 1000 in Custom Field 1 Character Limit.")
        }
    }

    @Test
    fun `rejects a text char limit above the backend maximum`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CUSTOMIZATION_CHAR_LIMIT_MAX + 1),
            instructions = INSTRUCTIONS,
        )

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE)
    }

    @Test
    fun `accepts an existing text field that keeps a stored char limit above the maximum`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, charLimit = LEGACY_CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField(ENGRAVING, LEGACY_CHAR_LIMIT)) }

        assertAccepted(data)
    }

    @Test
    fun `accepts a legacy char limit column that keeps a stored char limit above the maximum`() {
        val data = customizable(CustomizationGroupData(name = ENGRAVING), instructions = INSTRUCTIONS).apply {
            customizationInputLimit = LEGACY_CHAR_LIMIT
            existingProduct = storedProduct(storedTextField(ENGRAVING, LEGACY_CHAR_LIMIT))
        }

        assertAccepted(data)
    }

    @Test
    fun `rejects a char limit above the maximum that differs from the stored one`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, charLimit = LEGACY_CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField(ENGRAVING, LEGACY_CHAR_LIMIT - 1)) }

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE)
    }

    @Test
    fun `rejects a char limit above the maximum on a field whose name is not stored`() {
        val data = customizable(
            CustomizationGroupData(name = COLOR, type = TEXT, charLimit = LEGACY_CHAR_LIMIT),
        ).apply { existingProduct = storedProduct(storedTextField(ENGRAVING, LEGACY_CHAR_LIMIT)) }

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE)
    }

    @Test
    fun `rejects more dropdown options than the backend allows`() {
        val maxOptions = settings.get(MAX_LIST_CUSTOMIZATION_CHOICES)
        val options = List(maxOptions + 1) { "Choice $it" }
        val data = customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN, options = options))

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_OPTIONS_INVALID)
            assertThat(key).isEqualTo("xlsx_bulk_uploader.error.customization_too_many_options")
            assertThat(englishMessage).isEqualTo("Custom Field 1 Options has too many choices. Use $maxOptions choices or fewer.")
        }
    }

    @Test
    fun `rejects a dropdown option longer than the backend allows`() {
        val maxOptionLength = settings.get(MAX_LIST_CUSTOMIZATION_CHOICE_CHARS)
        val options = listOf("Gold", "S".repeat(maxOptionLength + 1))
        val data = customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN, options = options))

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_OPTIONS_INVALID)
            assertThat(key).isEqualTo("xlsx_bulk_uploader.error.customization_option_too_long")
            assertThat(englishMessage).isEqualTo(
                "A choice in Custom Field 1 Options is too long. Keep each choice to $maxOptionLength characters or fewer.",
            )
        }
    }

    @Test
    fun `rejects duplicated dropdown options`() {
        val data = customizable(
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = listOf("Gold", "Silver", "Gold")),
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_OPTIONS_INVALID)
            assertThat(key).isEqualTo("xlsx_bulk_uploader.error.customization_duplicate_options")
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_OPTIONS.name)
        }
    }

    @Test
    fun `rejects dropdown options that differ only by surrounding whitespace`() {
        val data = customizable(
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = listOf("Gold", "Gold ")),
        )

        assertThat(assertRejected(data).key).isEqualTo("xlsx_bulk_uploader.error.customization_duplicate_options")
    }

    @Test
    fun `rejects more customizations than the backend allows`() {
        settings.writeSingleValue(MAX_ACTIVE_CUSTOMIZATION_FIELDS, 2)
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CHAR_LIMIT),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
            CustomizationGroupData(name = LOGO, type = FILE),
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_TOO_MANY_FIELDS)
            assertThat(englishMessage).isEqualTo(
                "A product can have up to 2 custom fields. Remove the extra ones and upload your file again.",
            )
        }
    }

    @Test
    fun `pluralizes the customization limit for a single allowed customization`() {
        settings.writeSingleValue(MAX_ACTIVE_CUSTOMIZATION_FIELDS, 1)
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CHAR_LIMIT),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
        )

        assertThat(assertRejected(data).englishMessage).isEqualTo(
            "A product can have only 1 custom field. Remove the extra ones and upload your file again.",
        )
    }

    @Test
    fun `rejects two customizations with the same name`() {
        val data = customizable(
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
            CustomizationGroupData(name = " $COLOR ", type = FILE),
        )

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_DUPLICATE_NAMES)
            assertThat(englishMessage).isEqualTo(
                "This product has more than one custom field named “Color”. Give each custom field its own name.",
            )
        }
    }

    @Test
    fun `treats the legacy customization columns as a nameless group one next to a named group`() {
        val data = customizable(
            CustomizationGroupData(),
            CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS),
            instructions = INSTRUCTIONS,
        )
        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)

        assertGroupOneNameMissing(data)
    }

    @Test
    fun `rejects legacy and group one char limits filled with different values`() {
        val data = customizable(CustomizationGroupData(name = ENGRAVING), instructions = INSTRUCTIONS)
        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)
        data.applyCustomizationGroupCharLimit(groupIndex = 0, value = OTHER_CHAR_LIMIT)

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(GROUP_CUSTOMIZATION_LEGACY_CONFLICT)
            assertThat(englishMessage).isEqualTo(
                "Customization Input Character Limit and Custom Field 1 Character Limit don’t match. Clear Customization Input Character " +
                    "Limit and keep your limit in Custom Field 1 Character Limit.",
            )
        }
    }

    @Test
    fun `accepts legacy and group one char limits filled with the same value`() {
        val data = customizable(CustomizationGroupData(name = ENGRAVING), instructions = INSTRUCTIONS)
        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)
        data.applyCustomizationGroupCharLimit(groupIndex = 0, value = CHAR_LIMIT)

        assertAccepted(data)
    }

    @Test
    fun `rejects required customization input together with a positive charge`() {
        val data = textCustomizable().apply {
            customizationInputRequired = true
            customizationCharge = EditablePriceColumn.BLANK
            euCustomizationCharge = FaireMoney(amountCents = 250L, currency = "EUR")
        }

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_REQUIRED_WITH_CHARGE)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_INPUT_REQUIRED.name)
            assertThat(englishMessage).isEqualTo(
                "A required customization can’t have a charge. Remove the charge, or set Customization Input " +
                    "Required to “No”.",
            )
        }
    }

    @Test
    fun `accepts required customization input when every charge is zero or blank`() {
        val data = textCustomizable().apply {
            customizationInputRequired = true
            customizationCharge = FaireMoney(amountCents = 0L, currency = USD)
            canadianCustomizationCharge = EditablePriceColumn.BLANK
        }

        assertAccepted(data)
    }

    @Test
    fun `rejects a customization minimum order quantity that is not a multiple of the case size`() {
        val data = textCustomizable(caseQuantity = 6, customizationMoq = 10)

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_MOQ.name)
            assertThat(englishMessage).isEqualTo(
                "Customization Minimum Order Quantity has to be a multiple of Case Size (6). Change one of the two values.",
            )
        }
    }

    @Test
    fun `accepts a customization minimum order quantity that is a multiple of the case size`() {
        assertAccepted(textCustomizable(caseQuantity = 6, customizationMoq = 12))
    }

    @Test
    fun `accepts a zero customization minimum order quantity whatever the case size`() {
        assertAccepted(textCustomizable(caseQuantity = 6, customizationMoq = 0))
    }

    @Test
    fun `a blank customization minimum order quantity is checked against the case size as the product minimum order quantity`() {
        assertAccepted(textCustomizable(caseQuantity = 6, customizationMoq = null))
        assertAccepted(textCustomizable(caseQuantity = 6, customizationMoq = null).apply { minOrderQuantity = 12 })

        val data = textCustomizable(caseQuantity = 6, customizationMoq = null).apply { minOrderQuantity = 10 }

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_MOQ.name)
        }
    }

    @Test
    fun `accepts a blank customization minimum order quantity when the stored product minimum order quantity is kept`() {
        val data = textCustomizable(caseQuantity = 6, customizationMoq = null).apply {
            existingProduct = storedProduct(caseSize = 6, customizationMoq = 10).copy(minOrderQuantity = 10L)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts any customization minimum order quantity when the case size is one or blank`() {
        assertAccepted(textCustomizable(caseQuantity = 1, customizationMoq = 7))
        assertAccepted(textCustomizable(caseQuantity = null, customizationMoq = 7))
    }

    @Test
    fun `accepts an existing product that keeps a stored customization minimum order quantity and case size`() {
        val data = textCustomizable(caseQuantity = 6, customizationMoq = 1).apply {
            existingProduct = storedProduct(caseSize = 6, customizationMoq = 1)
        }

        assertAccepted(data)
    }

    @Test
    fun `rejects an existing product whose changed customization minimum order quantity does not fit the case size`() {
        val data = textCustomizable(caseQuantity = 6, customizationMoq = 10).apply {
            existingProduct = storedProduct(caseSize = 6, customizationMoq = 1)
        }

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE)
    }

    @Test
    fun `rejects an existing product whose changed case size does not fit the customization minimum order quantity`() {
        val data = textCustomizable(caseQuantity = 4, customizationMoq = 6).apply {
            existingProduct = storedProduct(caseSize = 6, customizationMoq = 6)
        }

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE)
    }

    @Test
    fun `ignores the customization minimum order quantity when the product is not customizable`() {
        val data = textCustomizable(caseQuantity = 6, customizationMoq = 10).apply { hasCustomization = false }

        assertAccepted(data)
    }

    @Test
    fun `rejects a required customization whose minimum order quantity differs from the product minimum order quantity`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 24)

        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_REQUIRED_MOQ_MISMATCH)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_MOQ.name)
            assertThat(englishMessage).isEqualTo(
                "A required custom field has to use the product’s minimum order quantity. " +
                    "Change Customization Minimum Order Quantity to match Minimum Order Quantity, or leave it blank.",
            )
        }
    }

    @Test
    fun `rejects a required customization whose minimum order quantity differs from the stored product minimum order quantity`() {
        val data = requiredCustomizable(productMoq = null, customizationMoq = 24).apply {
            existingProduct = storedProduct(caseSize = 1, customizationMoq = 24).copy(minOrderQuantity = 12L)
        }

        assertThat(assertRejected(data).code).isEqualTo(CUSTOMIZATION_REQUIRED_MOQ_MISMATCH)
    }

    @Test
    fun `accepts a required customization whose minimum order quantity matches the product minimum order quantity`() {
        assertAccepted(requiredCustomizable(productMoq = 12, customizationMoq = 12))
    }

    @Test
    fun `accepts a required customization with a blank minimum order quantity`() {
        assertAccepted(requiredCustomizable(productMoq = 12, customizationMoq = null))
    }

    @Test
    fun `accepts an optional customization whose minimum order quantity differs from the product minimum order quantity`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 24).apply { customizationInputRequired = false }

        assertAccepted(data)
    }

    @Test
    fun `accepts a required customization minimum order quantity when the product has none yet`() {
        assertAccepted(requiredCustomizable(productMoq = null, customizationMoq = 24))
    }

    @Test
    fun `rejects a required customization on an open sizing product whose minimum order quantity is neither zero nor the per-style one`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 24).apply {
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertOpenSizingRequiredMoqRejected(data)
    }

    @Test
    fun `rejects a required customization with a mismatched minimum order quantity on an open pack row`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 24).apply {
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK
        }

        assertOpenSizingRequiredMoqRejected(data)
    }

    @Test
    fun `rejects a required customization with a mismatched minimum order quantity on a stored open sizing product`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 24).apply {
            existingProduct = Product(minOrderQuantity = 0L, perStyleMinOrderQuantity = 12L)
        }

        assertOpenSizingRequiredMoqRejected(data)
    }

    @Test
    fun `accepts a required customization with the per-style minimum order quantity on an open sizing product`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 12).apply {
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts a required customization with the stored per-style minimum order quantity on an open pack row`() {
        val data = requiredCustomizable(productMoq = null, customizationMoq = 12).apply {
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK
            existingProduct = Product(minOrderQuantity = 0L, perStyleMinOrderQuantity = 12L)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts a required customization with a per-style minimum order quantity that is not a multiple of the case size`() {
        val data = textCustomizable(caseQuantity = 4, customizationMoq = 6).apply {
            minOrderQuantity = 6
            customizationInputRequired = true
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts a required customization with a zero minimum order quantity on an open sizing product`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 0).apply {
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts a blank required customization minimum order quantity on an open sizing product with a case size`() {
        val data = textCustomizable(caseQuantity = 4, customizationMoq = null).apply {
            minOrderQuantity = 6
            customizationInputRequired = true
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts a blank minimum order quantity for a stored required customization on an open sizing product with a case size`() {
        val data = textCustomizable(caseQuantity = 4, customizationMoq = null).apply {
            minOrderQuantity = 6
            existingProduct = Product(
                minOrderQuantity = 0L,
                perStyleMinOrderQuantity = 6L,
                customizations = listOf(
                    ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = ENGRAVING,
                        minOrderQuantity = 0L,
                        required = true,
                        active = true,
                    ),
                ),
            )
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `accepts an optional customization with the per-style minimum order quantity on an open sizing product`() {
        val data = requiredCustomizable(productMoq = 12, customizationMoq = 12).apply {
            customizationInputRequired = false
            setSellingMethod(SellingMethod.OPEN_SIZING)
        }

        assertAccepted(data)
    }

    @Test
    fun `rejects a custom lead time on a product that is not customizable`() {
        with(assertRejected(leadTimeOnNonCustomizableProduct())) {
            assertThat(code).isEqualTo(CUSTOMIZATION_LEAD_TIME_REQUIRES_FIELDS)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_LEAD_TIME.name)
            assertThat(englishMessage).isEqualTo(
                "Custom Lead Time only applies to custom products. Set Customizable to “Yes” and fill in at least one custom field, or " +
                    "clear Custom Lead Time.",
            )
        }
    }

    @Test
    fun `rejects a custom lead time on a customizable product with no customization filled in`() {
        val data = customizable(customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS)

        assertThat(validateChunk(listOf(row(rowNumber = 1, data = data)))).isFalse()
        assertThat(logger.rowErrors.map { it.second.code }).containsExactly(
            CUSTOMIZATION_LEAD_TIME_REQUIRES_FIELDS,
            GROUP_REQUIRED_MISSING,
        )
    }

    @Test
    fun `accepts a custom lead time on a product with a text customization`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, charLimit = CHAR_LIMIT),
            customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS,
            instructions = INSTRUCTIONS,
        )

        assertAccepted(data)
    }

    @Test
    fun `warns that dropdown and file customizations are not shown in older native apps`() {
        val rows = listOf(
            customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS)),
            customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN, options = COLORS)),
        ).mapIndexed { index, data -> row(index, data) }

        val valid = validateChunk(rows)

        assertThat(valid).isTrue()
        with(logger) {
            assertThat(rowErrors).isEmpty()
            assertThat(rowWarnings.map { it.first }).containsExactlyElementsOf(rows)
            assertThat(rowWarnings.map { it.second }.distinct()).hasSize(1)
        }
        with(logger.rowWarnings.first().second) {
            assertThat(code).isEqualTo(NOTE_CUSTOMIZATION_NATIVE_APP_UNSUPPORTED)
            assertThat(englishMessage).isEqualTo(
                "This product uses List of options or File upload customizations. " +
                    "Retailers on older versions of the Faire app will not see it until they update the app.",
            )
        }
    }

    @Test
    fun `does not warn about native apps for text-only customizations`() {
        val data = customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, charLimit = CHAR_LIMIT),
        )

        assertAccepted(data)
    }

    @Test
    fun `does not warn about native apps when the product is rejected`() {
        assertRejected(customizable(CustomizationGroupData(name = COLOR, type = DROPDOWN)))

        assertThat(logger.rowWarnings).isEmpty()
    }

    @Test
    fun `logs every error against all rows of the product`() {
        val rows = listOf(
            customizable(CustomizationGroupData(type = DROPDOWN)),
            customizable(CustomizationGroupData(type = DROPDOWN)),
        ).mapIndexed { index, data -> row(index, data) }

        val valid = validateChunk(rows)

        assertThat(valid).isFalse()
        assertThat(logger.rowErrors.map { it.first }).containsOnly(rows)
        assertThat(logger.rowErrors.map { it.second.code }).containsExactly(
            CUSTOMIZATION_NAME_MISSING,
            CUSTOMIZATION_OPTIONS_MISSING,
        )
    }

    private fun assertAccepted(data: ProductOrOptionData, expectWarning: Boolean = false) {
        assertThat(validateChunk(listOf(row(rowNumber = 1, data = data)))).isTrue()
        with(logger) {
            assertThat(rowErrors).isEmpty()
            assertThat(rowWarnings).hasSize(if (expectWarning) 1 else 0)
        }
    }

    private fun assertOpenSizingRequiredMoqRejected(data: ProductOrOptionData) {
        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_REQUIRED_MOQ_MISMATCH)
            assertThat(columnIdentifier).isEqualTo(CUSTOMIZATION_MOQ.name)
            assertThat(englishMessage).isEqualTo(
                "A required custom field on an open sizing product can’t have its own minimum order quantity. " +
                    "Set Customization Minimum Order Quantity to 0, or leave it blank.",
            )
        }
    }

    private fun assertRejected(data: ProductOrOptionData): BulkImportError {
        assertThat(validateChunk(listOf(row(rowNumber = 1, data = data)))).isFalse()
        return logger.rowErrors.single().second
    }

    private fun assertGroupOneNameMissing(data: ProductOrOptionData) {
        with(assertRejected(data)) {
            assertThat(code).isEqualTo(CUSTOMIZATION_NAME_MISSING)
            assertThat(columnIdentifier).isEqualTo(CUSTOM_FIELD_1_NAME.name)
            assertThat(englishMessage).isEqualTo("This custom field needs a name. Add one in Custom Field 1 Name. Retailers see this name when they order.")
        }
    }

    private fun validateChunk(rows: List<ProductOrOptionDataRow>): Boolean {
        return validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = rows,
            logger = logger,
        )
    }

    private fun row(rowNumber: Int, data: ProductOrOptionData): ProductOrOptionDataRow =
        ProductOrOptionDataRow(rowNumber = rowNumber, productOrOptionData = data, rowGroupHasErrors = false)

    private fun leadTimeOnNonCustomizableProduct(): ProductOrOptionData = ProductOrOptionData(
        brandToken = brandToken,
        hasCustomization = false,
        customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS,
    )

    private fun storedProduct(caseSize: Long, customizationMoq: Long): Product = Product(
        unitMultiplier = caseSize,
        customizationsV2 = ProductCustomizationsV2(minOrderQuantity = customizationMoq),
    )

    private fun storedProduct(vararg customizations: ProductCustomizationV2): Product = Product(
        customizationsV2 = ProductCustomizationsV2(customizations = customizations.toList()),
    )

    private fun storedTextField(name: String, charLimit: Int): ProductCustomizationV2 = ProductCustomizationV2(
        fieldName = name,
        type = CustomizationType.TEXT,
        retailerInputMaxChars = charLimit.toLong(),
        active = true,
    )

    private fun textCustomizable(caseQuantity: Int? = null, customizationMoq: Int? = null): ProductOrOptionData {
        return customizable(
            CustomizationGroupData(name = ENGRAVING, type = TEXT, charLimit = CHAR_LIMIT),
            caseQuantity = caseQuantity,
            customizationMoq = customizationMoq,
        )
    }

    private fun requiredCustomizable(productMoq: Int?, customizationMoq: Int?): ProductOrOptionData {
        return textCustomizable(caseQuantity = 1, customizationMoq = customizationMoq).apply {
            minOrderQuantity = productMoq
            customizationInputRequired = true
        }
    }

    private fun customizable(
        vararg groups: CustomizationGroupData,
        customLeadTimeRange: CustomLeadTimeRange? = null,
        instructions: String? = null,
        caseQuantity: Int? = null,
        customizationMoq: Int? = null,
    ): ProductOrOptionData {
        val data = ProductOrOptionData(
            brandToken = brandToken,
            hasCustomization = true,
            caseQuantity = caseQuantity,
            customizationMOQ = customizationMoq,
            customizationInstructions = instructions,
            customizationCharge = FaireMoney(amountCents = 0L, currency = USD),
            customLeadTimeRange = customLeadTimeRange,
        )
        for ((index, group) in groups.withIndex()) { data.updateCustomizationGroup(index) { group } }
        return data
    }
}
