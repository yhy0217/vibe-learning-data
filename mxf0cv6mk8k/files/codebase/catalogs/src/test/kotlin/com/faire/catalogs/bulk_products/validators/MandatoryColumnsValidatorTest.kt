package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.MandatoryColumnsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.CustomizationFieldsSettings
import com.faire.settings.FakeSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Engraved pen"
private const val INSTRUCTIONS = "Enter the initials to engrave"
private const val FIELD_NAME = "Engraving"
private const val CHAR_LIMIT = 20
private const val CUSTOMIZATION_MOQ_VALUE = 12

private val TEXT_FIELD_WITHOUT_CHAR_LIMIT = CustomizationGroupData(name = FIELD_NAME, type = CustomizationFieldType.TEXT)
private val DROPDOWN_FIELD = CustomizationGroupData(
    name = FIELD_NAME,
    type = CustomizationFieldType.DROPDOWN,
    options = listOf("Gold", "Silver"),
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class MandatoryColumnsValidatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings = FakeSettings.create(
        definitions = setOf(CustomizationFieldsSettings, CatalogsBulkProductsSetting),
    )
    private val validator = MandatoryColumnsValidator(
        stringTranslator = FakeEnglishStringTranslator(),
        settings = settings,
    )

    init {
        settings.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
    }

    @Test
    fun `improvements on - legacy columns alone still pass`() {
        val row = customizableRow(legacyInstructions = INSTRUCTIONS, legacyCharLimit = CHAR_LIMIT)

        assertValid(row)
    }

    @Test
    fun `improvements on - instructions and char limit are optional`() {
        val row = customizableRow()

        assertValid(row)
    }

    @Test
    fun `improvements on - a text group 1 without a char limit passes`() {
        val row = customizableRow(groupOne = TEXT_FIELD_WITHOUT_CHAR_LIMIT)

        assertValid(row)
    }

    @Test
    fun `improvements on - a dropdown group 1 passes without the legacy columns`() {
        val row = customizableRow(groupOne = DROPDOWN_FIELD)

        assertValid(row)
    }

    @Test
    fun `improvements on - customization MOQ is optional`() {
        val row = customizableRow(
            legacyInstructions = INSTRUCTIONS,
            legacyCharLimit = CHAR_LIMIT,
            customizationMoq = null,
        )

        assertValid(row)
    }

    @Test
    fun `improvements on - core improvements report nothing when every customization column is blank`() {
        settings.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val row = customizableRow(customizationMoq = null)

        assertValid(row)
    }

    @Test
    fun `non customizable rows have no customization requirements`() {
        val row = row(ProductOrOptionData(brandToken = brandToken, name = PRODUCT_NAME, hasCustomization = false))

        assertValid(row)
    }

    private fun assertValid(row: ProductOrOptionDataRow) {
        val logger = RecordingImportLogger()

        val valid = validator.validate(row, logger)

        assertThat(valid).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    private fun customizableRow(
        legacyInstructions: String? = null,
        legacyCharLimit: Int? = null,
        groupOne: CustomizationGroupData = CustomizationGroupData(),
        customizationMoq: Int? = CUSTOMIZATION_MOQ_VALUE,
    ): ProductOrOptionDataRow {
        val data = ProductOrOptionData(
            brandToken = brandToken,
            name = PRODUCT_NAME,
            hasCustomization = true,
            customizationInstructions = legacyInstructions,
            customizationMOQ = customizationMoq,
            customizationGroups = listOf(groupOne) + CustomizationGroupData.emptyGroups().drop(1),
        ).apply { applyLegacyCustomizationInputLimit(legacyCharLimit) }
        return row(data)
    }

    private fun row(data: ProductOrOptionData): ProductOrOptionDataRow =
        ProductOrOptionDataRow(rowNumber = 1, productOrOptionData = data, rowGroupHasErrors = false)
}
