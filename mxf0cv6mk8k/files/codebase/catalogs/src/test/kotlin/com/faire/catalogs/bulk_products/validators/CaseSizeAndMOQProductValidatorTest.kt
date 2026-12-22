package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMOQProductValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.Product
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREPACK_OPTION_NAME = "Size|Prepack"
private const val REQUESTED_DRAFT_CASE_SIZE_WARNING = "Draft: case size was not 1"
private const val CASE_SIZE_IGNORED_WARNING = "Case size 6 was ignored"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CaseSizeAndMOQProductValidatorTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider>()
    private val settings = mockk<Settings>()
    private val brandToken = Token.generate<BRAND>()

    private val validator = CaseSizeAndMOQProductValidator(
        stringTranslator = stringTranslator,
        productVariationOptionNamesProvider = productVariationOptionNamesProvider,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        every { productVariationOptionNamesProvider.get() } returns fakeProductVariationOptionNames()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        every {
            stringTranslator.get(
                "xlsx_bulk_uploader.warning.requested_draft_case_size_not_one",
                mapOf("caseSize" to 6),
            )
        } returns REQUESTED_DRAFT_CASE_SIZE_WARNING
        every {
            stringTranslator.get("xlsx_bulk_uploader.warning.kept_existing_case_size_not_one", mapOf("caseSize" to 6))
        } returns CASE_SIZE_IGNORED_WARNING
    }

    @Test
    fun `validateChunk ignores the case size and keeps the status on an edit sold by the item with case size greater than one`() {
        val existingProduct = Product(token = "p_existing", lifecycleState = Product.LifecycleState.PUBLISHED)
        val firstData = ProductOrOptionData(
            existingProduct = existingProduct,
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
        ).apply { setSellingMethod(SellingMethod.BY_THE_ITEM) }
        val secondData = ProductOrOptionData(
            existingProduct = existingProduct,
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
        ).apply { setSellingMethod(SellingMethod.BY_THE_ITEM) }
        val firstRow = rowFor(firstData, rowNumber = 0)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(firstRow, rowFor(secondData, rowNumber = 1)), logger)).isTrue()
        assertThat(firstData.caseQuantity).isNull()
        assertThat(secondData.caseQuantity).isNull()
        assertThat(firstData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(secondData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(firstRow to CASE_SIZE_IGNORED_WARNING)
    }

    @Test
    fun `validateChunk still rejects an edit sold by the item with case size greater than one when core improvements are disabled`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing", lifecycleState = Product.LifecycleState.PUBLISHED),
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
        ).apply { setSellingMethod(SellingMethod.BY_THE_ITEM) }
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data, rowNumber = 0)), logger)).isFalse()
        assertThat(data.caseQuantity).isEqualTo(6)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk does not draft a published sibling when only the first already-Draft row has by-the-item case size greater than one`() {
        val draftData = ProductOrOptionData(
            status = ProductOrOptionStatus.DRAFT,
            caseQuantity = 6,
            minOrderQuantity = 1,
        ).apply { setSellingMethod(SellingMethod.BY_THE_ITEM) }
        val publishedData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 1,
            minOrderQuantity = 1,
        ).apply { setSellingMethod(SellingMethod.BY_THE_ITEM) }
        val draftRow = rowFor(draftData, rowNumber = 0)
        val publishedRow = rowFor(publishedData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(draftRow, publishedRow), logger)).isTrue()
        assertThat(draftData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(publishedData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(draftRow to REQUESTED_DRAFT_CASE_SIZE_WARNING)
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
