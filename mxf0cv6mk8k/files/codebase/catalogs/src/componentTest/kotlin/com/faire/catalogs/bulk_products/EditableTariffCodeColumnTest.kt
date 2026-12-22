package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.EditableTariffCodeColumn
import com.faire.catalogs.bulk_products.service.EditableTariffCodeColumn.Companion.TARIFF_VALUE_LENGTH
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.FakeMysqlModule
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.faire.xlsx.columns.readAndValidateFailure
import com.faire.xlsx.columns.readAndValidateSuccess
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EditableTariffCodeColumnTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(FakeMysqlModule, TestSettingsMementoModule, SeededLocaleKeyModule, TestStringTranslatorModule)
        .build()

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var actionScope: ActionScope

    @Test
    fun `read and validate`() {
        val columnDisplayName = "Tariff Code"
        val wrongLengthMessage =
            "$columnDisplayName needs exactly $TARIFF_VALUE_LENGTH digits. Check the code for a missing or extra digit."
        val nonDigitMessage = "$columnDisplayName can only include numbers. Remove any letters, symbols, or spaces."

        val column = EditableTariffCodeColumn(
            columnIndex = 1,
            displayName = columnDisplayName,
            stringTranslator = stringTranslator,
        )

        assertThat(column.readAndValidateSuccess("123456").value as String).isEqualTo("123456")

        // empty cell
        assertThat(column.readAndValidateSuccess("").value as String).isEqualTo("")

        // with commas and period
        assertThat(column.readAndValidateSuccess("12.34,56").value as String).isEqualTo("123456")

        // more than 6 digits
        with(column.readAndValidateFailure("1234567")) {
            assertThat(englishMessage).isEqualTo(wrongLengthMessage)
            assertThat(localizedMessage).isEqualTo(wrongLengthMessage)
        }

        // less than 6 digits
        with(column.readAndValidateFailure("12345")) {
            assertThat(englishMessage).isEqualTo(wrongLengthMessage)
            assertThat(localizedMessage).isEqualTo(wrongLengthMessage)
        }

        // non-english message
        actionScope.create(LocaleKey.FRENCH.seedMap()).inScope {
            with(column.readAndValidateFailure("12345")) {
                assertThat(englishMessage).isEqualTo(wrongLengthMessage)
                assertThat(localizedMessage).isEqualTo(
                    stringTranslator.get(
                        LocaleKey.FRENCH,
                        "xlsx_bulk_uploader.column_validation.error.tariff_number_of_digits",
                        columnDisplayName,
                        TARIFF_VALUE_LENGTH,
                    ),
                )
            }
        }

        // includes non digit value
        with(column.readAndValidateFailure("12345a")) {
            assertThat(englishMessage).isEqualTo(nonDigitMessage)
            assertThat(localizedMessage).isEqualTo(nonDigitMessage)
        }

        // non-english message
        actionScope.create(LocaleKey.FRENCH.seedMap()).inScope {
            with(column.readAndValidateFailure("12345a")) {
                assertThat(englishMessage).isEqualTo(nonDigitMessage)
                assertThat(localizedMessage).isEqualTo(
                    stringTranslator.get(
                        LocaleKey.FRENCH,
                        "xlsx_bulk_uploader.column_validation.error.tariff_only_digits",
                        columnDisplayName,
                    ),
                )
            }
        }
    }
}
