package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.DUPLICATE_PREPACK
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MIXED_PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.COUNTERFEIT_PRODUCT
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT
import com.faire.product.exceptions.ProductValidationException.Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.product.exceptions.ProductValidationException.Type.WHOLESALE_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_UNMAPPED
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_VALIDATION
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_CODE_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_INVALID_VALUE
import com.faire.proto.data.BulkProductImportIssue.Code.CODE_UNKNOWN
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_REQUIRED_MOQ_MISMATCH
import com.faire.proto.data.BulkProductImportIssue.Code.DATE_ORDER_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.DATE_PAST_PUBLISH_ONLY
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_PRICES
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_VALUE_TOO_LONG
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_TRUNCATED
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_UNREADABLE
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_EXISTS
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.PREPACK_DUPLICATE
import com.faire.proto.data.BulkProductImportIssue.Code.PREPACK_OPTION_CONFLICT
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_MALFORMED
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_RATIO_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.SYS_SIBLING_FAILED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Properties

private const val BULK_PRODUCTS_STRINGS = "catalogs_brand_bulk_products_migrating/strings_en.properties"
private const val CORE_CSV_STRINGS = "core_csv/strings_en.properties"
private const val UNKNOWN_KEY = "xlsx_bulk_uploader.error.not_a_real_key"
private val ISSUE_KEY_PATTERN = Regex(
    "^(xlsx_bulk_uploader\\.(error|warning|column_validation\\.error)|xslx_bulk_uploader\\.error|" +
        "backend_csv\\.column_validation\\.error)\\..+",
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportIssueCodeInfoTest {
    @Test
    fun `every issue code has an info entry with the same name`() {
        val codes = Code.entries.filter { it != CODE_UNKNOWN }

        assertThat(BulkImportIssueCodeInfo.entries.map { it.code }).containsExactlyElementsOf(codes)
        assertThat(BulkImportIssueCodeInfo.entries).allMatch { it.name == it.code.name }
    }

    @Test
    fun `no key or catalogs type is listed under two codes`() {
        val keys = BulkImportIssueCodeInfo.entries.flatMap { it.keys }
        val productTypes = BulkImportIssueCodeInfo.entries.flatMap { it.productValidationTypes }
        val prepackTypes = BulkImportIssueCodeInfo.entries.flatMap { it.prepackValidationTypes }

        assertThat(keys).doesNotHaveDuplicates()
        assertThat(productTypes).doesNotHaveDuplicates()
        assertThat(prepackTypes).doesNotHaveDuplicates()
    }

    @Test
    fun `every bulk upload error and warning key has an issue code`() {
        val issueKeys = listOf(BULK_PRODUCTS_STRINGS, CORE_CSV_STRINGS)
            .flatMap { loadKeys(it) }
            .filter { ISSUE_KEY_PATTERN.matches(it) }

        assertThat(issueKeys).hasSizeGreaterThan(100)
        assertThat(issueKeys).noneMatch { BulkImportIssueCodeInfo.codeForKey(it) == null }
    }

    @Test
    fun `keys resolve to the code of their family`() {
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.product_name_exists")).isEqualTo(ID_NAME_EXISTS)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.prepack_options_mismatched_skus"))
            .isEqualTo(PREPACK_OPTION_CONFLICT)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.warning.saved_as_draft_missing_prices")).isEqualTo(DRAFT_MISSING_PRICES)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.warning.saved_as_draft_value_too_long")).isEqualTo(DRAFT_VALUE_TOO_LONG)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.column_validation.error.gtin_invalid")).isEqualTo(CELL_CODE_INVALID)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.warning.truncated_file")).isEqualTo(FILE_TRUNCATED)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.error_in_chunk")).isEqualTo(SYS_SIBLING_FAILED)
        assertThat(BulkImportIssueCodeInfo.codeForKey("backend_csv.column_validation.error.valid_data_option")).isEqualTo(CELL_INVALID_VALUE)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.expected_ship_date_end_is_before_start"))
            .isEqualTo(DATE_ORDER_INVALID)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.n41_file_not_read")).isEqualTo(FILE_UNREADABLE)
    }

    @Test
    fun `bulk upload keys for shared errors use the code of the error they replace`() {
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.valid_price")).isEqualTo(PRICE_MALFORMED)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.name_missing")).isEqualTo(ID_NAME_MISSING)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.tariff_code_too_long")).isEqualTo(CELL_CODE_INVALID)
        assertThat(BulkImportIssueCodeInfo.codeForKey("xlsx_bulk_uploader.error.retail_price_needs_to_be_between_wholesale_multiple"))
            .isEqualTo(PRICE_RATIO_INVALID)
    }

    @Test
    fun `unknown key has no code`() {
        assertThat(BulkImportIssueCodeInfo.codeForKey(UNKNOWN_KEY)).isNull()
    }

    @Test
    fun `service exception with a bulk upload key uses the bulk upload code`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey("xlsx_bulk_uploader.error.product_name_exists")).isEqualTo(ID_NAME_EXISTS)
    }

    @Test
    fun `service exception with a mapped catalogs key uses its specific code`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(GTIN_INVALID_CHECK_DIGIT.localizationKey)).isEqualTo(CELL_CODE_INVALID)
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(DUPLICATE_PREPACK.localizationKey!!)).isEqualTo(PREPACK_DUPLICATE)
    }

    @Test
    fun `service exception with another catalogs validation key is catalogs validation`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(COUNTERFEIT_PRODUCT.localizationKey)).isEqualTo(CATALOGS_VALIDATION)
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(WHOLESALE_PRICE_IS_NON_POSITIVE.localizationKey))
            .isEqualTo(CATALOGS_VALIDATION)
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(MIXED_PREPACK.localizationKey!!)).isEqualTo(CATALOGS_VALIDATION)
    }

    @Test
    fun `every catalogs validation type resolves to a mapped code`() {
        val keys = ProductValidationException.Type.entries.map { it.localizationKey } +
            PrepackProductCollectionValidationException.Type.entries.mapNotNull { it.localizationKey }

        assertThat(keys.map { BulkImportIssueCodeInfo.codeForServiceExceptionKey(it) }).doesNotContain(CATALOGS_UNMAPPED)
    }

    @Test
    fun `service exception with an unknown key is catalogs unmapped`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceExceptionKey(UNKNOWN_KEY)).isEqualTo(CATALOGS_UNMAPPED)
    }

    @Test
    fun `every catalogs validation type resolves by its service error code`() {
        val errorCodes = ProductValidationException.Type.entries.map { ProductValidationException(it).errorCode } +
            PrepackProductCollectionValidationException.Type.entries.map {
                PrepackProductCollectionValidationException(it).errorCode
            }

        assertThat(errorCodes.map { BulkImportIssueCodeInfo.codeForServiceErrorCode(it) }).doesNotContainNull()
    }

    @Test
    fun `mapped catalogs service error code uses its specific code`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode(ProductValidationException(GTIN_INVALID_CHECK_DIGIT).errorCode))
            .isEqualTo(CELL_CODE_INVALID)
        assertThat(
            BulkImportIssueCodeInfo.codeForServiceErrorCode(
                ProductValidationException(RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE).errorCode,
            ),
        ).isEqualTo(PRICE_RATIO_INVALID)
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode(ProductValidationException(ORDER_BY_DATE_IS_IN_THE_PAST).errorCode))
            .isEqualTo(DATE_PAST_PUBLISH_ONLY)
        assertThat(
            BulkImportIssueCodeInfo.codeForServiceErrorCode(
                ProductValidationException(MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION).errorCode,
            ),
        ).isEqualTo(CUSTOMIZATION_REQUIRED_MOQ_MISMATCH)
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode(PrepackProductCollectionValidationException(DUPLICATE_PREPACK).errorCode))
            .isEqualTo(PREPACK_DUPLICATE)
    }

    @Test
    fun `other catalogs service error code is catalogs validation`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode(ProductValidationException(COUNTERFEIT_PRODUCT).errorCode))
            .isEqualTo(CATALOGS_VALIDATION)
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode(PrepackProductCollectionValidationException(MIXED_PREPACK).errorCode))
            .isEqualTo(CATALOGS_VALIDATION)
    }

    @Test
    fun `unknown service error code has no code`() {
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode("ProductValidationException.NOT_A_REAL_TYPE")).isNull()
        assertThat(BulkImportIssueCodeInfo.codeForServiceErrorCode("SomeOtherException.$COUNTERFEIT_PRODUCT")).isNull()
    }

    private fun loadKeys(resource: String): Set<String> {
        val properties = Properties()
        checkNotNull(javaClass.classLoader.getResourceAsStream(resource)) { "Missing $resource" }
            .use { properties.load(it) }
        return properties.stringPropertyNames()
    }
}
