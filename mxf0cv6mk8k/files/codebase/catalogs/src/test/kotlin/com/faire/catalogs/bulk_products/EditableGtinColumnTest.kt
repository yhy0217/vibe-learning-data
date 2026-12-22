package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.EditableGtinColumn
import com.faire.catalogs.bulk_products.service.EditableGtinColumn.Companion.GTIN_INVALID_KEY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.GTIN_MAX_LENGTH
import com.faire.xlsx.columns.readAndValidateFailure
import com.faire.xlsx.columns.readAndValidateSuccess
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val COLUMN_HEADER = "GTIN"
private const val VALID_GTIN = "12345670"
private const val INVALID_CHECK_DIGIT_GTIN = "012345678904"
private const val NON_NUMERIC_GTIN = "1234567A"
private const val WRONG_LENGTH_GTIN = "123456789"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EditableGtinColumnTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true) {
        every { get(any<LocaleKey>(), GTIN_INVALID_KEY, any<Map<String, Any>>()) } returns "invalid gtin"
        every { get(GTIN_INVALID_KEY, any<Map<String, Any>>()) } returns "invalid gtin"
        every {
            get(any<LocaleKey>(), "backend_csv.column_validation.error.max_length", any(), any())
        } returns "too long"
        every { get("backend_csv.column_validation.error.max_length", any(), any()) } returns "too long"
    }
    private val column = EditableGtinColumn(
        columnIndex = 0,
        displayName = COLUMN_HEADER,
        decorator = { this.gtinCode = it },
        writeFunction = { it.gtinCode },
        stringTranslator = stringTranslator,
    )

    @Test
    fun `accepts a valid gtin and a blank cell`() {
        assertThat(column.readAndValidateSuccess(VALID_GTIN).value).isEqualTo(VALID_GTIN)
        assertThat(column.readAndValidateSuccess("").value).isEqualTo("")
        assertThat(column.readAndValidateSuccess("  ").value).isEqualTo("")
    }

    @Test
    fun `rejects an invalid check digit non-numeric and wrong-length gtin`() {
        for (value in listOf(INVALID_CHECK_DIGIT_GTIN, NON_NUMERIC_GTIN, WRONG_LENGTH_GTIN)) {
            with(column.readAndValidateFailure(value)) {
                assertThat(key).isEqualTo(GTIN_INVALID_KEY)
                assertThat(englishMessage).isEqualTo("invalid gtin")
            }
        }
    }

    @Test
    fun `rejects a gtin longer than the max length before check-digit validation`() {
        with(column.readAndValidateFailure("1".repeat(GTIN_MAX_LENGTH + 1))) {
            assertThat(key).isEqualTo("backend_csv.column_validation.error.max_length")
        }
    }
}
