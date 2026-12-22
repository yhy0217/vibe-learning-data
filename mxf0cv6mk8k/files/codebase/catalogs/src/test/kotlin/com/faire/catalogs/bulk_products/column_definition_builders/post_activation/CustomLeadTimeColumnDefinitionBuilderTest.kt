package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.CustomizationColumnBuilderTestSupport.COLUMN_INDEX
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CustomLeadTimeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.errors.service.toBulkImportError
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_INVALID_VALUE
import com.faire.xlsx.result.XlsxResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomLeadTimeColumnDefinitionBuilderTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings = CustomizationColumnBuilderTestSupport.customizationSettings()
    private val builder = CustomizationColumnBuilderTestSupport.builderInjector(settings, brandToken)
        .getInstance(CustomLeadTimeColumnDefinitionBuilder::class.java)

    @Test
    fun `brand token falls back to the manually set bulk upload brand when none is passed`() {
        assertThat(builder.buildColumnDefinition(CUSTOM_LEAD_TIME, COLUMN_INDEX)).isNotNull()
    }

    @Test
    fun `parses preset labels and leaves a blank cell as no override`() {
        val leadTimeColumn = builder.buildColumnDefinition(CUSTOM_LEAD_TIME, COLUMN_INDEX, brandToken)!!

        val withRange = ProductOrOptionData().decoratedBy(leadTimeColumn, "15 - 21 days")
        val openEnded = ProductOrOptionData().decoratedBy(leadTimeColumn, "90+ days")
        val blank = ProductOrOptionData(customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS)
            .decoratedBy(leadTimeColumn, "")

        with(leadTimeColumn) {
            assertThat(displayName).isEqualTo("Custom Lead Time")
            assertThat(getPermissibleValues()!!.values).containsExactly(
                "1 - 3 days",
                "4 - 7 days",
                "8 - 10 days",
                "11 - 14 days",
                "15 - 21 days",
                "22 - 30 days",
                "30 - 45 days",
                "46 - 60 days",
                "61 - 90 days",
                "90+ days",
            )
            assertThat(write(withRange).value).isEqualTo("15 - 21 days")
        }
        assertThat(withRange.customLeadTimeRange).isEqualTo(CustomLeadTimeRange.FIFTEEN_TO_TWENTY_ONE_DAYS)
        assertThat(openEnded.customLeadTimeRange).isEqualTo(CustomLeadTimeRange.NINETY_PLUS_DAYS)
        assertThat(blank.customLeadTimeRange).isNull()
    }

    @Test
    fun `rejects a value that is not one of the preset ranges as an invalid cell value`() {
        val leadTimeColumn = builder.buildColumnDefinition(CUSTOM_LEAD_TIME, COLUMN_INDEX, brandToken)!!

        val result = leadTimeColumn.readAndValidate("2 weeks")

        assertThat(result).isInstanceOf<XlsxResult.Failure>()
        val columnError = (result as XlsxResult.Failure).error
        assertThat(columnError.key).isEqualTo("backend_csv.column_validation.error.valid_data_option")
        assertThat(columnError.englishMessage).isEqualTo(
            "'2 weeks' is not a valid value for Custom Lead Time - use the drop down or check the " +
                "\"Data Options\" tab to copy/paste.",
        )
        with(columnError.toBulkImportError(FakeEnglishStringTranslator())) {
            assertThat(key).isEqualTo("xlsx_bulk_uploader.error.valid_data_option")
            assertThat(code).isEqualTo(CELL_INVALID_VALUE)
            assertThat(englishMessage).isEqualTo(
                "“2 weeks” isn’t one of the options for Custom Lead Time. " +
                    "Choose a value from the dropdown, or copy one from the Data Options tab.",
            )
        }
    }

    @Test
    fun `rejects near misses of the preset labels rather than coercing them to a range`() {
        val leadTimeColumn = builder.buildColumnDefinition(CUSTOM_LEAD_TIME, COLUMN_INDEX, brandToken)!!

        assertThat(leadTimeColumn.readAndValidate("15-21 days")).isInstanceOf<XlsxResult.Failure>()
        assertThat(leadTimeColumn.readAndValidate("15")).isInstanceOf<XlsxResult.Failure>()
        assertThat(leadTimeColumn.readAndValidate("10 - 20 days")).isInstanceOf<XlsxResult.Failure>()
        assertThat(leadTimeColumn.readAndValidate("90 days")).isInstanceOf<XlsxResult.Failure>()
    }

    @Test
    fun `has sheet values`() {
        with(builder.buildColumnDefinitionSheetValues(brandToken, CUSTOM_LEAD_TIME)) {
            assertThat(descriptionText)
                .isEqualTo("The lead time range for customized items. Leave blank to default to your shop lead time.")
            assertThat(mandatoryOrOptionalText).isEqualTo("Optional, defaults to shop lead time")
        }
    }
}
