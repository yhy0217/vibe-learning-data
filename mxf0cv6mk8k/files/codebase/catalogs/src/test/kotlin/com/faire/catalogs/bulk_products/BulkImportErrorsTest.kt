package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.errors.service.toBulkImportError
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_CASE_SIZE_NOT_ONE
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_MALFORMED
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.result.getXlsxError
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val KEY = "xlsx_bulk_uploader.warning.saved_as_draft_case_size_not_one"
private const val ENGLISH_MESSAGE = "english"
private const val LOCALIZED_MESSAGE = "localized"
private const val CASE_QUANTITY = 6
private val NAMED_ARGS = mapOf("count" to 2)
private const val SHARED_PRICE_KEY = "backend_csv.column_validation.error.valid_price"
private const val UNREADABLE_PRICE = "9.90 GBP"
private const val PRICE_COLUMN = "USD Unit Wholesale Price"
private const val BULK_PRICE_MESSAGE =
    "“9.90 GBP” isn’t a valid price for USD Unit Wholesale Price. Enter numbers only, like 12.50, without currency symbols."

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportErrorsTest {
    private val stringTranslator = mockk<StringTranslator>()

    @Test
    fun `getError keeps its key and code`() {
        every { stringTranslator.get(any<LocaleKey>(), KEY, CASE_QUANTITY) } returns ENGLISH_MESSAGE
        every { stringTranslator.get(KEY, CASE_QUANTITY) } returns LOCALIZED_MESSAGE

        assertThat(stringTranslator.getError(KEY, CASE_QUANTITY)).isEqualTo(
            BulkImportError(
                englishMessage = ENGLISH_MESSAGE,
                localizedMessage = LOCALIZED_MESSAGE,
                key = KEY,
                code = DRAFT_CASE_SIZE_NOT_ONE,
            ),
        )
    }

    @Test
    fun `getWarning without arguments uses the translation without arguments`() {
        every { stringTranslator.get(any<LocaleKey>(), KEY) } returns ENGLISH_MESSAGE
        every { stringTranslator.get(KEY) } returns LOCALIZED_MESSAGE

        assertThat(stringTranslator.getWarning(KEY)).isEqualTo(
            BulkImportError(
                englishMessage = ENGLISH_MESSAGE,
                localizedMessage = LOCALIZED_MESSAGE,
                key = KEY,
                code = DRAFT_CASE_SIZE_NOT_ONE,
            ),
        )
    }

    @Test
    fun `getWarning with positional arguments uses the positional translation`() {
        every { stringTranslator.get(any<LocaleKey>(), KEY, CASE_QUANTITY) } returns ENGLISH_MESSAGE
        every { stringTranslator.get(KEY, CASE_QUANTITY) } returns LOCALIZED_MESSAGE

        assertThat(stringTranslator.getWarning(KEY, CASE_QUANTITY)).isEqualTo(
            BulkImportError(
                englishMessage = ENGLISH_MESSAGE,
                localizedMessage = LOCALIZED_MESSAGE,
                key = KEY,
                code = DRAFT_CASE_SIZE_NOT_ONE,
            ),
        )
    }

    @Test
    fun `getWarning with named arguments uses the named translation`() {
        every { stringTranslator.get(any<LocaleKey>(), KEY, NAMED_ARGS) } returns ENGLISH_MESSAGE
        every { stringTranslator.get(KEY, NAMED_ARGS) } returns LOCALIZED_MESSAGE

        assertThat(stringTranslator.getWarning(KEY, NAMED_ARGS)).isEqualTo(
            BulkImportError(
                englishMessage = ENGLISH_MESSAGE,
                localizedMessage = LOCALIZED_MESSAGE,
                key = KEY,
                code = DRAFT_CASE_SIZE_NOT_ONE,
            ),
        )
    }

    @Test
    fun `xlsx error keeps its key and code`() {
        val xlsxError = XlsxError(englishMessage = ENGLISH_MESSAGE, localizedMessage = LOCALIZED_MESSAGE, key = KEY)

        assertThat(xlsxError.toBulkImportError(stringTranslator)).isEqualTo(
            BulkImportError(
                englishMessage = ENGLISH_MESSAGE,
                localizedMessage = LOCALIZED_MESSAGE,
                key = KEY,
                code = DRAFT_CASE_SIZE_NOT_ONE,
            ),
        )
    }

    @Test
    fun `xlsx error without a key has no code`() {
        val xlsxError = XlsxError(englishMessage = ENGLISH_MESSAGE, localizedMessage = LOCALIZED_MESSAGE)

        assertThat(xlsxError.toBulkImportError(stringTranslator))
            .isEqualTo(BulkImportError(englishMessage = ENGLISH_MESSAGE, localizedMessage = LOCALIZED_MESSAGE))
    }

    @Test
    fun `xlsx error with a shared column key uses the bulk upload key and copy`() {
        val englishStringTranslator = FakeEnglishStringTranslator()
        val xlsxError = englishStringTranslator.getXlsxError(SHARED_PRICE_KEY, UNREADABLE_PRICE, PRICE_COLUMN)

        assertThat(xlsxError.englishMessage).isEqualTo("'9.90 GBP' is not a valid price value for USD Unit Wholesale Price")
        assertThat(xlsxError.toBulkImportError(englishStringTranslator)).isEqualTo(
            BulkImportError(
                englishMessage = BULK_PRICE_MESSAGE,
                localizedMessage = BULK_PRICE_MESSAGE,
                key = "xlsx_bulk_uploader.error.valid_price",
                code = PRICE_MALFORMED,
            ),
        )
    }
}
