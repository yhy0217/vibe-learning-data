package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_2_OPTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_2_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_3_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.CustomizationColumnBuilderTestSupport.COLUMN_INDEX
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CustomizationGroupColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.result.XlsxResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CHAR_LIMIT = "12"
private const val NAME = "Engraving text"
private const val OTHER_CHAR_LIMIT = "40"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomizationGroupColumnDefinitionBuilderTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings = CustomizationColumnBuilderTestSupport.customizationSettings()
    private val builder = CustomizationColumnBuilderTestSupport.builderInjector(settings, brandToken)
        .getInstance(CustomizationGroupColumnDefinitionBuilder::class.java)

    @Test
    fun `brand token falls back to the manually set bulk upload brand when none is passed`() {
        assertThat(builder.buildColumnDefinition(CUSTOM_FIELD_1_NAME, COLUMN_INDEX)).isNotNull()
    }

    @Test
    fun `group columns are numbered in their headers and write into their group`() {
        val nameColumn = groupColumn(CUSTOM_FIELD_1_NAME)
        val typeColumn = groupColumn(CUSTOM_FIELD_2_TYPE)
        val charLimitColumn = groupColumn(CUSTOM_FIELD_3_CHARACTER_LIMIT)

        with(nameColumn) {
            assertThat(displayName).isEqualTo("Custom Field 1 Name")
            assertThat(maxValueLength).isNull()
        }
        assertThat(typeColumn.displayName).isEqualTo("Custom Field 2 Type")
        with(charLimitColumn) {
            assertThat(displayName).isEqualTo("Custom Field 3 Character Limit")
            assertThat(width).isEqualTo(displayName.length + 2)
        }

        val data = ProductOrOptionData()
            .decoratedBy(nameColumn, " $NAME ")
            .decoratedBy(typeColumn, "list of options")
            .decoratedBy(charLimitColumn, OTHER_CHAR_LIMIT)

        with(data) {
            assertThat(customizationGroups[0].name).isEqualTo(NAME)
            assertThat(customizationGroups[1].type).isEqualTo(CustomizationFieldType.DROPDOWN)
            assertThat(customizationGroups[2].charLimit).isEqualTo(OTHER_CHAR_LIMIT.toInt())
        }
        assertThat(nameColumn.write(data).value).isEqualTo(NAME)
        assertThat(typeColumn.write(data).value).isEqualTo("List of options")
        assertThat(charLimitColumn.write(data).value).isEqualTo(OTHER_CHAR_LIMIT.toInt())
    }

    @Test
    fun `type column offers Text input, List of options and File upload and treats a blank cell as no type`() {
        val typeColumn = groupColumn(CUSTOM_FIELD_2_TYPE)

        assertThat(typeColumn.getPermissibleValues()!!.values)
            .containsExactly("Text input", "List of options", "File upload")

        val data = ProductOrOptionData().decoratedBy(typeColumn, "")

        assertThat(data.customizationGroups[1].type).isNull()
        assertThat(typeColumn.readAndValidate("Checkbox")).isInstanceOf<XlsxResult.Failure>()
    }

    @Test
    fun `type column still accepts the legacy Text, Dropdown and File labels`() {
        val typeColumn = groupColumn(CUSTOM_FIELD_2_TYPE)

        val legacyLabelsToTypes = mapOf(
            "Text" to CustomizationFieldType.TEXT,
            "dropdown" to CustomizationFieldType.DROPDOWN,
            " FILE " to CustomizationFieldType.FILE,
        )

        for ((legacyLabel, expectedType) in legacyLabelsToTypes) {
            val data = ProductOrOptionData().decoratedBy(typeColumn, legacyLabel)

            assertThat(data.customizationGroups[1].type).isEqualTo(expectedType)
        }
    }

    @Test
    fun `blank group cells leave the group empty`() {
        val data = ProductOrOptionData()
            .decoratedBy(groupColumn(CUSTOM_FIELD_1_NAME), "")
            .decoratedBy(groupColumn(CUSTOM_FIELD_1_CHARACTER_LIMIT), "")
            .decoratedBy(groupColumn(CUSTOM_FIELD_2_OPTIONS), " , ")

        assertThat(data.customizationGroups).isEqualTo(CustomizationGroupData.emptyGroups())
    }

    @Test
    fun `options are split on the comma delimiter and trimmed`() {
        val optionsColumn = groupColumn(CUSTOM_FIELD_2_OPTIONS)

        val data = ProductOrOptionData().decoratedBy(optionsColumn, "Gold , Silver ,Rose gold, ")

        assertThat(data.customizationGroups[1].options).containsExactly("Gold", "Silver", "Rose gold")
        assertThat(optionsColumn.write(data).value).isEqualTo("Gold,Silver,Rose gold")
    }

    @Test
    fun `group one char limit stays separate from the legacy column and flags conflicts`() {
        val charLimitColumn = groupColumn(CUSTOM_FIELD_1_CHARACTER_LIMIT)

        val agreeing = ProductOrOptionData()
            .apply { applyLegacyCustomizationInputLimit(CHAR_LIMIT.toInt()) }
            .decoratedBy(charLimitColumn, CHAR_LIMIT)

        with(agreeing) {
            assertThat(customizationGroups[0].charLimit).isEqualTo(CHAR_LIMIT.toInt())
            assertThat(customizationInputLimit).isEqualTo(CHAR_LIMIT.toInt())
            assertThat(hasLegacyCustomizationConflict()).isFalse()
        }

        val conflicting = ProductOrOptionData()
            .apply { applyLegacyCustomizationInputLimit(CHAR_LIMIT.toInt()) }
            .decoratedBy(charLimitColumn, OTHER_CHAR_LIMIT)

        with(conflicting) {
            assertThat(customizationGroups[0].charLimit).isEqualTo(OTHER_CHAR_LIMIT.toInt())
            assertThat(customizationInputLimit).isEqualTo(CHAR_LIMIT.toInt())
            assertThat(hasLegacyCustomizationConflict()).isTrue()
        }
    }

    @Test
    fun `every group column has sheet values`() {
        for (identifier in CustomizationGroupColumns.identifiers) {
            with(builder.buildColumnDefinitionSheetValues(brandToken, identifier)) {
                assertThat(descriptionText).isNotBlank()
                assertThat(mandatoryOrOptionalText).isNotBlank()
            }
        }
        with(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_FIELD_1_NAME)) {
            assertThat(validValuesText).isEqualTo("Text of 70 characters or fewer")
            assertThat(mandatoryOrOptionalText)
                .isEqualTo("Mandatory for Custom Field 1. A customizable product needs at least one custom field")
        }
        assertThat(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_FIELD_2_NAME).mandatoryOrOptionalText)
            .isEqualTo("Mandatory if anything else in Custom Field 2 is filled")
        with(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_FIELD_2_TYPE)) {
            assertThat(descriptionText).isEqualTo(
                "The input type for Custom Field 2. Choose \"Text input\" for free-form text input, " +
                    "\"List of options\" for selectable options or \"File upload\" for a file the retailer uploads " +
                    "(png, jpg, pdf). Fill in Custom Field 2 Options only for \"List of options\" and " +
                    "Custom Field 2 Character Limit only for \"Text input\"; leave both blank for \"File upload\".",
            )
            assertThat(mandatoryOrOptionalText).isEqualTo("Optional, defaults to Text input when blank")
        }
        assertThat(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_FIELD_2_OPTIONS).descriptionText)
            .isEqualTo(
                "Comma-separated list of selectable choices if Custom Field 2 Type is set to \"List of options\" " +
                    "(e.g., Gold, Silver, Rose Gold).",
            )
        with(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_FIELD_3_CHARACTER_LIMIT)) {
            assertThat(descriptionText).isEqualTo(
                "The maximum number of characters the retailer can enter if Custom Field 3 Type is set to " +
                    "\"Text input\".",
            )
            assertThat(validValuesText).isEqualTo("A positive number of 1000 or fewer")
            assertThat(mandatoryOrOptionalText)
                .isEqualTo("Mandatory for Text input custom fields, defaults to 1000 when blank. Leave blank for other types")
        }
    }

    private fun groupColumn(identifier: ProductColumnIdentifier): ColumnDefinition<ProductOrOptionData> =
        builder.buildColumnDefinition(identifier, COLUMN_INDEX, brandToken)!!
}
