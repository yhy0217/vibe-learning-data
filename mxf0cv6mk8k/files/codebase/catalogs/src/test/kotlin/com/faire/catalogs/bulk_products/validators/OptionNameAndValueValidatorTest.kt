package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.OptionNameAndValueValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREPACK_OPTION_NAME = "Size|Prepack"
private const val REQUESTED_DRAFT_OPTION_MISMATCH_WARNING = "Draft: option name and value mismatch"
private const val OPTION_1_NAME_HEADER = "Option 1 Name"
private const val OPTION_1_VALUE_HEADER = "Option 1 Value"
private const val OPTION_2_NAME_HEADER = "Option 2 Name"
private const val OPTION_2_VALUE_HEADER = "Option 2 Value"
private const val OPTION_NAME_KEPT_WARNING = "Option 1 Name was empty, so Color was kept"
private const val OPTION_VALUE_IGNORED_WARNING = "Material in Option 2 Name was ignored"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class OptionNameAndValueValidatorTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider>()
    private val settings = mockk<Settings>()
    private val brandToken = Token.generate<BRAND>()

    private val validator = OptionNameAndValueValidator(
        stringTranslator = stringTranslator,
        settings = settings,
        productVariationOptionNamesProvider = productVariationOptionNamesProvider,
    )

    @BeforeEach
    fun setUp() {
        every { productVariationOptionNamesProvider.get() } returns fakeProductVariationOptionNames()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        every { stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_option_mismatch") } returns
            REQUESTED_DRAFT_OPTION_MISMATCH_WARNING
        every { stringTranslator.get("xlsx_bulk_uploader.option_1_name_header") } returns OPTION_1_NAME_HEADER
        every { stringTranslator.get("xlsx_bulk_uploader.option_1_value_header") } returns OPTION_1_VALUE_HEADER
        every { stringTranslator.get("xlsx_bulk_uploader.option_2_name_header") } returns OPTION_2_NAME_HEADER
        every { stringTranslator.get("xlsx_bulk_uploader.option_2_value_header") } returns OPTION_2_VALUE_HEADER
        every {
            stringTranslator.get(
                "xlsx_bulk_uploader.warning.kept_existing_option_name",
                mapOf("columnName" to OPTION_1_NAME_HEADER, "optionName" to "Color"),
            )
        } returns OPTION_NAME_KEPT_WARNING
        every {
            stringTranslator.get(
                "xlsx_bulk_uploader.warning.kept_existing_option_value",
                mapOf(
                    "value" to "Material",
                    "columnName" to OPTION_2_NAME_HEADER,
                    "emptyColumnName" to OPTION_2_VALUE_HEADER,
                ),
            )
        } returns OPTION_VALUE_IGNORED_WARNING
    }

    @Test
    fun `validateChunk keeps the existing option name on an edit when the name is empty`() {
        val data = ProductOrOptionData(
            existingProduct = existingProductWithColorOption(),
            status = ProductOrOptionStatus.PUBLISHED,
            option1Value = "Red",
        )
        val row = rowFor(data, rowNumber = 0)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.option1Name).isEqualTo("Color")
        assertThat(data.option1Value).isEqualTo("Red")
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(row to OPTION_NAME_KEPT_WARNING)
        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk keeps the existing option name on every row of a multi-option edit`() {
        val existingProduct = existingProductWithColorOption()
        val redData = ProductOrOptionData(
            existingProduct = existingProduct,
            status = ProductOrOptionStatus.PUBLISHED,
            option1Value = "Red",
        )
        val blueData = ProductOrOptionData(
            existingProduct = existingProduct,
            status = ProductOrOptionStatus.PUBLISHED,
            option1Value = "Blue",
        )
        val redRow = rowFor(redData, rowNumber = 0)
        val blueRow = rowFor(blueData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(redRow, blueRow), logger)).isTrue()
        assertThat(redData.option1Name).isEqualTo("Color")
        assertThat(blueData.option1Name).isEqualTo("Color")
        assertThat(validator.validate(redRow, logger)).isTrue()
        assertThat(validator.validate(blueRow, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk ignores a stray option name on an edit when the product has no such option`() {
        val data = ProductOrOptionData(
            existingProduct = existingProductWithColorOption(),
            status = ProductOrOptionStatus.PUBLISHED,
            option1Name = "Color",
            option1Value = "Red",
            option2Name = "Material",
        )
        val row = rowFor(data, rowNumber = 0)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.option2Name).isNull()
        assertThat(data.option2Value).isNull()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(row to OPTION_VALUE_IGNORED_WARNING)
        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk still rejects an edit with an option name but no value for an existing option`() {
        val data = ProductOrOptionData(
            existingProduct = existingProductWithColorOption(),
            status = ProductOrOptionStatus.PUBLISHED,
            option1Name = "Color",
        )
        val row = rowFor(data, rowNumber = 0)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.option1Name).isEqualTo("Color")
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
        assertThat(validator.validate(row, logger)).isFalse()
    }

    @Test
    fun `validateChunk leaves edits untouched when core improvements are disabled`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        val data = ProductOrOptionData(
            existingProduct = existingProductWithColorOption(),
            status = ProductOrOptionStatus.PUBLISHED,
            option1Value = "Red",
        )
        val row = rowFor(data, rowNumber = 0)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.option1Name).isNull()
        assertThat(validator.validate(row, logger)).isFalse()
    }

    private fun existingProductWithColorOption(): Product {
        return Product(
            token = "p_existing",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            options = listOf(ProductOption(variations = listOf(ProductVariation(name = "Color", value_ = "Red")))),
        )
    }

    @Test
    fun `validateChunk does not draft a published sibling when only an already-Draft row has an option mismatch`() {
        val draftData = ProductOrOptionData(
            status = ProductOrOptionStatus.DRAFT,
            option1Name = "Size",
            option2Value = "BABY",
        )
        val publishedData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            option1Name = "Size",
            option1Value = "Small",
        )
        val draftRow = rowFor(draftData, rowNumber = 0)
        val publishedRow = rowFor(publishedData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(draftRow, publishedRow), logger)).isTrue()
        assertThat(draftData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(publishedData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(draftRow to REQUESTED_DRAFT_OPTION_MISMATCH_WARNING)
        assertThat(logger.rowErrors).isEmpty()
    }

    private fun validateChunk(
        rows: List<ProductOrOptionDataRow>,
        logger: RecordingImportLogger,
    ): Boolean {
        return validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = rows,
            logger = logger,
        )
    }

    private fun rowFor(data: ProductOrOptionData, rowNumber: Int): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(rowNumber = rowNumber, productOrOptionData = data, rowGroupHasErrors = false)
    }

    private fun fakeProductVariationOptionNames(): ProductVariationOptionNames {
        return ProductVariationOptionNames(
            bulkUploaderMultipleOptionSuffix = "|Multiple",
            bulkUploaderSizeOptionName = "size",
            bulkUploaderPrepackOptionName = PREPACK_OPTION_NAME,
            bulkUploaderMultipleSizeOptionName = "Size|Multiple",
            bulkUploaderPrepackMultiple = "Size|Prepack|Multiple",
            bulkUploaderMultiplePrepack = "Size|Multiple|Prepack",
            reservedOptionNames = setOf(
                PREPACK_OPTION_NAME,
                "Size|Multiple",
                "Size|Prepack|Multiple",
                "Size|Multiple|Prepack",
            ),
            sizeOptionNames = setOf("size", PREPACK_OPTION_NAME, "Size|Multiple"),
        )
    }
}
