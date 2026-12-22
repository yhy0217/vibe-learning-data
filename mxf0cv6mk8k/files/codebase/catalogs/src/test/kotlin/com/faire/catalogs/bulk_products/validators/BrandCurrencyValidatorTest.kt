package com.faire.catalogs.bulk_products.validators

import com.faire.address.PriceGeoConstraints.EU_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.MEX_PRICE_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.service.BrandCatalogCurrency
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.BrandCurrencyValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants
import com.faire.core.money.moneyOf
import com.faire.localization.StringTranslator
import com.faire.persistence.WriteSession
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.xlsx.columns.EditablePriceColumn
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREPACK_OPTION_NAME = "Size|Prepack"
private const val SAVED_AS_DRAFT_WARNING = "Saved as Draft: pricing was missing"
private const val REQUESTED_DRAFT_WARNING = "Draft: pricing was missing"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandCurrencyValidatorTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider>()
    private val brandCatalogCurrencyProvider = mockk<ActionScoped<BrandCatalogCurrency>>()
    private val geoSpecificPricing = mockk<GeoSpecificPricing>()
    private val settings = mockk<Settings>()
    private val brandToken = Token.generate<BRAND>()

    private val validator = BrandCurrencyValidator(
        stringTranslator = stringTranslator,
        productVariationOptionNamesProvider = productVariationOptionNamesProvider,
        brandCatalogCurrencyProvider = brandCatalogCurrencyProvider,
        geoSpecificPricing = geoSpecificPricing,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        every { productVariationOptionNamesProvider.get() } returns fakeProductVariationOptionNames()
        every { brandCatalogCurrencyProvider.get() } returns BrandCatalogCurrency(CurrencyUnit.EUR)
        every {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(CurrencyUnit.EUR)
        } returns EU_PRICE_GEOCONSTRAINT
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        every { stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_prices") } returns
            SAVED_AS_DRAFT_WARNING
        every { stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_missing_prices") } returns
            REQUESTED_DRAFT_WARNING
    }

    @Test
    fun `validate skips draft products regardless of price`() {
        val row = rowFor(ProductOrOptionData(status = ProductOrOptionStatus.DRAFT))
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validate skips deleted options regardless of price`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                optionStatus = ProductOrOptionStatus.DELETED,
            ),
        )
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validate skips prepack option edits on existing products regardless of price`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                existingProduct = Product(token = "p_existing"),
                option1Name = PREPACK_OPTION_NAME,
                option1Value = "1-2; S-M",
            ),
        )
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validate still requires pricing for a new prepack product`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                option1Name = PREPACK_OPTION_NAME,
                option1Value = "1-2; S-M",
            ),
        )
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isFalse()
        assertThat(logger.rowErrors).hasSize(1)
        assertThat(logger.rowErrors.single().first).containsExactly(row)
    }

    @Test
    fun `validate passes when only shop currency wholesale price is present`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            ),
        )

        assertThat(validator.validate(row, RecordingImportLogger())).isTrue()
    }

    @Test
    fun `validate passes when only shop currency retail price is present`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
            ),
        )

        assertThat(validator.validate(row, RecordingImportLogger())).isTrue()
    }

    @Test
    fun `validate passes when only USD wholesale price is present`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                wholesalePrice = moneyOf(11_00L, CurrencyUnit.USD),
            ),
        )

        assertThat(validator.validate(row, RecordingImportLogger())).isTrue()
    }

    @Test
    fun `validate passes when only USD retail price is present`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                retailPrice = moneyOf(22_00L, CurrencyUnit.USD),
            ),
        )

        assertThat(validator.validate(row, RecordingImportLogger())).isTrue()
    }

    @Test
    fun `validate fails and logs an error when neither shop currency nor USD pricing is present`() {
        val row = rowFor(ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED))
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isFalse()
        assertThat(logger.rowErrors).hasSize(1)
        assertThat(logger.rowErrors.single().first).containsExactly(row)
    }

    @Test
    fun `validate treats the blank price sentinel as missing pricing`() {
        val row = rowFor(
            ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                euWholesalePrice = EditablePriceColumn.BLANK,
                euRetailPrice = EditablePriceColumn.BLANK,
                wholesalePrice = EditablePriceColumn.BLANK,
                retailPrice = EditablePriceColumn.BLANK,
            ),
        )

        assertThat(validator.validate(row, RecordingImportLogger())).isFalse()
    }

    @Test
    fun `validateChunk does not draft when core improvements are disabled`() {
        val data = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
        assertThat(validator.validate(row, logger)).isFalse()
    }

    @Test
    fun `validateChunk drafts the whole group when pricing is missing and core improvements are on`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val pricedRowData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
        )
        val missingPriceData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val pricedRow = rowFor(pricedRowData, rowNumber = 0)
        val missingPriceRow = rowFor(missingPriceData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(pricedRow, missingPriceRow), logger)).isTrue()
        assertThat(pricedRowData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(missingPriceData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(pricedRowData.optionStatus).isNull()
        assertThat(missingPriceData.optionStatus).isNull()
        assertThat(logger.rowWarningMessages).containsExactly(missingPriceRow to SAVED_AS_DRAFT_WARNING)
        assertThat(logger.rowErrors).isEmpty()
        assertThat(validator.validate(pricedRow, logger)).isTrue()
        assertThat(validator.validate(missingPriceRow, logger)).isTrue()
    }

    @Test
    fun `validateChunk warns on every unpriced option in the group`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val firstUnpricedData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val secondUnpricedData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val firstUnpricedRow = rowFor(firstUnpricedData, rowNumber = 0)
        val secondUnpricedRow = rowFor(secondUnpricedData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(firstUnpricedRow, secondUnpricedRow), logger)).isTrue()
        assertThat(firstUnpricedData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(secondUnpricedData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(
            firstUnpricedRow to SAVED_AS_DRAFT_WARNING,
            secondUnpricedRow to SAVED_AS_DRAFT_WARNING,
        )
    }

    @Test
    fun `validateChunk does not draft when only a deleted option is missing prices`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val pricedRowData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            optionStatus = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
        )
        val deletedOptionData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            optionStatus = ProductOrOptionStatus.DELETED,
        )
        val pricedRow = rowFor(pricedRowData, rowNumber = 0)
        val deletedOptionRow = rowFor(deletedOptionData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(pricedRow, deletedOptionRow), logger)).isTrue()
        assertThat(pricedRowData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(pricedRowData.optionStatus).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(deletedOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(deletedOptionData.optionStatus).isEqualTo(ProductOrOptionStatus.DELETED)
        assertThat(logger.rowWarningMessages).isEmpty()
        assertThat(validator.validate(pricedRow, logger)).isTrue()
        assertThat(validator.validate(deletedOptionRow, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk drafts when status is omitted on a new product`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData()
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk drafts when status is omitted on an existing published product`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_published", lifecycleState = Product.LifecycleState.PUBLISHED),
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk does not draft when status is omitted on an existing draft product`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_draft", lifecycleState = Product.LifecycleState.DRAFT),
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isNull()
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk drafts when status is omitted on an existing unpublished product`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_unpublished", lifecycleState = Product.LifecycleState.UNPUBLISHED),
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
        assertThat(validator.validate(row, logger)).isTrue()
    }

    @Test
    fun `validateChunk drafts an unpublished row that is missing prices`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(status = ProductOrOptionStatus.UNPUBLISHED)
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
        assertThat(validator.validate(row, logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk logs requested-draft copy when a sheet Draft is missing prices`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to REQUESTED_DRAFT_WARNING)
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk does not draft a priced published sibling when only an already-Draft row is missing prices`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val draftData = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val publishedData = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            optionStatus = ProductOrOptionStatus.PUBLISHED,
            euRetailPrice = moneyOf(12_00L, CurrencyUnit.EUR),
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
        )
        val draftRow = rowFor(draftData, rowNumber = 0)
        val publishedRow = rowFor(publishedData, rowNumber = 1)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(draftRow, publishedRow), logger)).isTrue()
        assertThat(draftData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(publishedData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(draftRow to REQUESTED_DRAFT_WARNING)
        assertThat(logger.rowErrors).isEmpty()
    }

    @Test
    fun `validateChunk does not warn on already-Draft missing prices when core improvements are disabled`() {
        val data = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk drafts a product with only a wholesale price for a country`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
            ukWholesalePrice = moneyOf(7_00L, CurrencyUnit.GBP),
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk drafts a product with a one-sided MXN price`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
            mexicanWholesalePrice = moneyOf(900_00L, CurrencyUnitConstants.MXN),
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk drafts a product whose retail price is the blank sentinel next to a wholesale price`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = EditablePriceColumn.BLANK,
        )
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk does not treat a price with no amount next to a retail price as one-sided`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
            euRetailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
            ukWholesalePrice = moneyOf(7_00L, CurrencyUnit.GBP).copy(amountCents = null),
            ukRetailPrice = moneyOf(14_00L, CurrencyUnit.GBP),
        )
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data)), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk does not warn about a one-sided price on a row that is already Draft`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.DRAFT,
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
        )
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data)), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk does not draft an existing prepack with a one-sided price`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            existingProduct = Product(token = "p_existing"),
            option1Name = PREPACK_OPTION_NAME,
            option1Value = "1-2; S-M",
            euWholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
        )
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data)), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validateChunk drafts a row with no prices for a shop currency the sheet has no columns for`() {
        useMexicanShopCurrency()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val row = rowFor(data)
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(row), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(row to SAVED_AS_DRAFT_WARNING)
    }

    @Test
    fun `validateChunk does not draft a row with USD prices for a shop currency the sheet has no columns for`() {
        useMexicanShopCurrency()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            wholesalePrice = moneyOf(11_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(22_00L, CurrencyUnit.USD),
        )
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data)), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validate fails a row with no prices for a shop currency the sheet has no columns for`() {
        useMexicanShopCurrency()
        val row = rowFor(ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED))
        val logger = RecordingImportLogger()

        assertThat(validator.validate(row, logger)).isFalse()
        assertThat(logger.rowErrors).hasSize(1)
    }

    @Test
    fun `validateChunk does not draft a row with only MXN prices for an MXN shop`() {
        useMexicanShopCurrency()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            mexicanWholesalePrice = moneyOf(900_00L, CurrencyUnitConstants.MXN),
            mexicanRetailPrice = moneyOf(1_800_00L, CurrencyUnitConstants.MXN),
        )
        val logger = RecordingImportLogger()

        assertThat(validateChunk(listOf(rowFor(data)), logger)).isTrue()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `validate passes a row with only MXN prices for an MXN shop`() {
        useMexicanShopCurrency()
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            mexicanWholesalePrice = moneyOf(900_00L, CurrencyUnitConstants.MXN),
            mexicanRetailPrice = moneyOf(1_800_00L, CurrencyUnitConstants.MXN),
        )
        val logger = RecordingImportLogger()

        assertThat(validator.validate(rowFor(data), logger)).isTrue()
        assertThat(logger.rowErrors).isEmpty()
    }

    private fun useMexicanShopCurrency() {
        val mxn = CurrencyUnit.of("MXN")
        every { brandCatalogCurrencyProvider.get() } returns BrandCatalogCurrency(mxn)
        every {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(mxn)
        } returns MEX_PRICE_GEOCONSTRAINT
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

    private fun rowFor(data: ProductOrOptionData, rowNumber: Int = 0): ProductOrOptionDataRow {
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

internal class RecordingImportLogger : ImportLogger {
    val rowErrors = mutableListOf<Pair<List<ProductOrOptionDataRow>, BulkImportError>>()
    val rowWarnings = mutableListOf<Pair<ProductOrOptionDataRow, BulkImportError>>()
    val rowWarningMessages: List<Pair<ProductOrOptionDataRow, String>>
        get() = rowWarnings.map { (row, warning) -> row to warning.localizedMessage }

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError): Unit = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) {
        rowErrors += productOrOptionDataRows to error
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable): Unit = Unit

    override fun logRowError(
        row: ProductOrOptionDataRow,
        error: BulkImportError,
        productToken: Token<PRODUCT>?,
    ) {
        rowErrors += listOf(row) to error
    }

    override fun logRowColumnErrors(
        rowNumber: Int,
        rowKey: String?,
        columnErrors: List<SheetParser.ColumnError>,
    ): Unit = Unit

    override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError): Unit = Unit

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        rowWarnings += row to warning
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>): Unit = Unit

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logFileError(error: BulkImportError): Unit = Unit

    override fun logRowQualityIssue(
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        message: String,
    ): Unit = Unit
}
