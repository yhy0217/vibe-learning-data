package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.EditablePreorderableColumn
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.FakeMysqlModule
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.faire.xlsx.columns.readAndValidateFailure
import com.faire.xlsx.columns.readAndValidateSuccess
import com.faire.xlsx.result.getXlsxError
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EditablePreorderableColumnTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(FakeMysqlModule, TestSettingsMementoModule, SeededLocaleKeyModule, TestStringTranslatorModule)
        .build()

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Test
    fun `read and validate`() {
        val column = EditablePreorderableColumn(
            columnIndex = 1,
            displayName = "Preorderable?",
            trueValueString = "Yes",
            falseValueString = "No",
            stringTranslator = stringTranslator,
        )

        assertThat(column.readAndValidateSuccess("    ").value).isNull()
        assertThat(column.readAndValidateSuccess(" Yes  ").value as Boolean).isTrue()
        assertThat(column.readAndValidateSuccess(" No ").value as Boolean).isFalse()

        assertThat(column.readAndValidateFailure(" foo ")).isEqualTo(
            stringTranslator.getXlsxError(
                "backend_csv.column_validation.error.valid_boolean_value",
                "foo",
                "Preorderable?",
                "Yes",
                "No",
            ),
        )

        // non-english message
        assertThat(column.readAndValidateFailure("False ")).isEqualTo(
            stringTranslator.getXlsxError(
                "backend_csv.column_validation.error.valid_boolean_value",
                "False",
                "Preorderable?",
                "Yes",
                "No",
            ),
        )
    }

    @Test
    fun `name does not have prefix when cell value is not set`() {
        val column = EditablePreorderableColumn(
            columnIndex = 1,
            displayName = "Preorderable?",
            trueValueString = "Yes",
            falseValueString = "No",
            stringTranslator = stringTranslator,
        )

        assertThat(column.readAndValidateSuccess("").value as? Boolean).isNull()

        val noPreorderableResult = column.readAndValidateSuccess("No")
        assertThat(noPreorderableResult.value as? Boolean).isFalse()

        val preorderableResult = column.readAndValidateSuccess("Yes")
        assertThat(preorderableResult.value as? Boolean).isTrue()

        val entity = ProductOrOptionData(name = "Bottomless Coffee Mug")
        with(noPreorderableResult.decorate(entity)) {
            assertThat(name).isEqualTo("Bottomless Coffee Mug")
            assertThat(preorderable).isFalse()
        }
        with(preorderableResult.decorate(entity)) {
            assertThat(name).isEqualTo("Bottomless Coffee Mug")
            assertThat(preorderable).isTrue()
        }
    }
}
