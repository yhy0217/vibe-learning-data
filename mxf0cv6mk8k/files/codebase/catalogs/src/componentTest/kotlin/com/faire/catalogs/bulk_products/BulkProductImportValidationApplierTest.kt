package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportValidationApplier
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.product.ProductBuilder
import com.faire.product.ProductOptionDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_REQUIRED_MOQ_MISMATCH
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.N41_LINESHEET
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val PRODUCT_NAME_HEADER_KEY = "xlsx_bulk_uploader.product_name_header"
private const val SELLING_METHOD_HEADER_KEY = "xlsx_bulk_uploader.selling_method_header"
private const val MIN_ORDER_QUANTITY_HEADER_KEY = "xlsx_bulk_uploader.min_order_quantity_header"
private const val CUSTOM_FIELD_NAME = "Engraving text"
private const val EXISTING_PRODUCT_NAME = "Vanilla Candle"
private const val RETRY_CREATE_TOKEN = "retry-create-token"

private object BulkProductImportValidationApplierTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        // DataConsistencyValidator only needs this to validate taxonomy attribute columns, which
                        // none of these tests exercise. The real generator drags in the entire column-definition
                        // graph (locale/session action scopes) that would otherwise need to be wired here.
                        bind<ColumnSetGeneratorProvider>().toInstance(mockk(relaxed = true))
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportValidationApplierTest {
    @MiskTestModule
    private val module = BulkProductImportValidationApplierTestModule

    @Inject
    private lateinit var applier: BulkProductImportValidationApplier

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productVariationOptionNamesProvider: ProductVariationOptionNamesProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().build().token
    }

    @Test
    fun `returns false and logs no errors for a fully valid draft product`() {
        val importLogger = RecordingImportLogger()
        val row = newRow()

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `returns false and logs no errors for a fully valid published product`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `logs error when product name is missing`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(name = "")

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.missing_required_field",
                stringTranslator.get("xlsx_bulk_uploader.product_name_header"),
            ).copy(columnIdentifier = PRODUCT_NAME.name),
        )
    }

    @Test
    fun `logs one missing required field error per field with its column when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = rowMissingNameSellingMethodAndMinimumOrderQuantity()

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).containsExactly(
            listOf(row) to missingRequiredFieldsError(PRODUCT_NAME_HEADER_KEY).copy(
                columnIdentifier = PRODUCT_NAME.name,
            ),
            listOf(row) to missingRequiredFieldsError(SELLING_METHOD_HEADER_KEY).copy(
                columnIdentifier = SELLING_METHOD.name,
            ),
            listOf(row) to missingRequiredFieldsError(MIN_ORDER_QUANTITY_HEADER_KEY).copy(
                columnIdentifier = MINIMUM_ORDER_QUANTITY.name,
            ),
        )
        assertThat(importLogger.rowErrors.map { (_, error) -> error.code }).containsOnly(GROUP_REQUIRED_MISSING)
    }

    @Test
    fun `logs one missing required fields error listing every field when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val importLogger = RecordingImportLogger()
        val row = rowMissingNameSellingMethodAndMinimumOrderQuantity()

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).containsExactly(
            listOf(row) to missingRequiredFieldsError(
                PRODUCT_NAME_HEADER_KEY,
                SELLING_METHOD_HEADER_KEY,
                MIN_ORDER_QUANTITY_HEADER_KEY,
            ),
        )
        assertThat(importLogger.rowErrors.single().second.columnIdentifier).isNull()
    }

    @Test
    fun `logs error when case pack minimum order quantity is negative`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(minOrderQuantity = -5)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.case_pack_moq_negative"),
        )
    }

    @Test
    fun `logs error when open sizing minimum order quantity is negative`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(
            caseQuantity = null,
            minOrderQuantity = -3,
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK,
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.open_pack_moq_bigger_than_one"),
        )
    }

    @Test
    fun `logs error when open sizing minimum order quantity is missing`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(
            caseQuantity = null,
            minOrderQuantity = null,
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK,
            configure = {
                option1Name = productVariationOptionNamesProvider.get().bulkUploaderSizeOptionName
                option1Value = "M"
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.open_pack_moq_bigger_than_one"),
        )
    }

    @Test
    fun `logs error when sold by the item with case size greater than one and the Draft fallback is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.by_the_item_case_size_not_one"),
        )
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `already-Draft row sold by the item with case size greater than one no longer hard-fails`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.DRAFT,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `already-Draft row sold by the item with case size greater than one logs requested-draft copy when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.DRAFT,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get(
                "xlsx_bulk_uploader.warning.requested_draft_case_size_not_one",
                mapOf("caseSize" to 6),
            ),
        )
    }

    @Test
    fun `drafts a new product instead of logging an error when sold by the item with case size greater than one and the Draft fallback is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val firstRow = newRow(
            rowNumber = 1,
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )
        val secondRow = newRow(
            rowNumber = 2,
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )

        val hasErrors = validate(listOf(firstRow, secondRow), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(firstRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(secondRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(importLogger.rowWarnings).containsExactly(
            firstRow to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_case_size_not_one", 6),
        )
    }

    @Test
    fun `ignores the case size and keeps the status of an edit sold by the item with case size greater than one`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val existingProduct = productBuilderProvider.get().setName("Existing Product").build(brandToken)
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            caseQuantity = 6,
            minOrderQuantity = 1,
            minOrderQuantityType = null,
            existingProduct = Product(token = existingProduct.token, brandToken = brandToken.id),
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                setSellingMethod(SellingMethod.BY_THE_ITEM)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.caseQuantity).isNull()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.kept_existing_case_size_not_one", mapOf("caseSize" to 6)),
        )
    }

    @Test
    fun `logs errors when option name and value parity is broken and the Draft fallback is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option2Value = "BABY"
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.both_columns_must_be_same_parity",
                stringTranslator.get("xlsx_bulk_uploader.option_1_name_header"),
                stringTranslator.get("xlsx_bulk_uploader.option_1_value_header"),
            ),
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.both_columns_must_be_same_parity",
                stringTranslator.get("xlsx_bulk_uploader.option_2_name_header"),
                stringTranslator.get("xlsx_bulk_uploader.option_2_value_header"),
            ),
        )
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `drafts the product instead of logging errors when option name and value parity is broken and the Draft fallback is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option2Value = "BABY"
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_option_mismatch"),
        )
    }

    @Test
    fun `logs requested-draft copy when an already-Draft row has an option name and value mismatch`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.DRAFT,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option2Value = "BABY"
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_option_mismatch"),
        )
    }

    @Test
    fun `drafts the product group when a later row has an option name and value mismatch`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val firstRow = newRow(
            rowNumber = 1,
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option1Value = "Small"
            },
        )
        val secondRow = newRow(
            rowNumber = 2,
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option1Value = null
            },
        )

        val hasErrors = validate(listOf(firstRow, secondRow), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(firstRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(firstRow.productOrOptionData.optionStatus).isNull()
        assertThat(secondRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(secondRow.productOrOptionData.optionStatus).isNull()
        assertThat(importLogger.rowWarnings).containsExactly(
            firstRow to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_option_mismatch"),
        )
    }

    @Test
    fun `does not draft a Multiple option whose value is blank`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = productVariationOptionNamesProvider.get().bulkUploaderMultipleSizeOptionName
                option1Value = null
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.both_columns_must_be_same_parity",
                stringTranslator.get("xlsx_bulk_uploader.option_1_name_header"),
                stringTranslator.get("xlsx_bulk_uploader.option_1_value_header"),
            ),
        )
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `does not draft mismatched rows that collapse to the same normalized option key`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val firstRow = newRow(
            rowNumber = 1,
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option1Value = null
            },
        )
        val secondRow = newRow(
            rowNumber = 2,
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Color"
                option1Value = null
            },
        )

        val hasErrors = validate(listOf(firstRow, secondRow), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(firstRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(secondRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `ignores a stray option name and keeps the status of an existing product without that option`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            existingProduct = Product(lifecycleState = Product.LifecycleState.PUBLISHED),
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = "Size"
                option1Value = null
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.option1Name).isNull()
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get(
                "xlsx_bulk_uploader.warning.kept_existing_option_value",
                mapOf(
                    "value" to "Size",
                    "columnName" to stringTranslator.get("xlsx_bulk_uploader.option_1_name_header"),
                    "emptyColumnName" to stringTranslator.get("xlsx_bulk_uploader.option_1_value_header"),
                ),
            ),
        )
    }

    @Test
    fun `does not claim a row was saved as Draft when a parity mismatch coincides with an option-length error`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            status = ProductOrOptionStatus.PUBLISHED,
            configure = {
                wholesalePrice = FaireMoney(amountCents = 8800L, currency = "USD")
                retailPrice = FaireMoney(amountCents = 16000L, currency = "USD")
                option1Name = null
                option1Value = "x".repeat(NAME_MAX_LENGTH + 1)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.option_values_too_long",
                NAME_MAX_LENGTH - (VARIATION_SEPARATOR.length * 2),
            ),
        )
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `logs error when order by date is after expected ship date`() {
        val importLogger = RecordingImportLogger()
        val shipByStartDate = clock.currentDateTime().plusDays(2)
        val row = newRow(
            configure = {
                this.shipByStartDate = shipByStartDate
                orderByDate = shipByStartDate.plusDays(1)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.order_by_date_after_ship_start_date"),
        )
    }

    @Test
    fun `logs error when ship by end date is before ship by start date`() {
        val importLogger = RecordingImportLogger()
        val shipByStartDate = clock.currentDateTime().plusDays(2)
        val row = newRow(
            configure = {
                this.shipByStartDate = shipByStartDate
                shipByEndDate = shipByStartDate.minusDays(1)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.expected_ship_date_end_is_before_start"),
        )
    }

    @Test
    fun `drops item weight without a unit and records the original value when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            configure = {
                setSellingMethod(SellingMethod.BY_THE_CASE)
                itemWeight = 3.0
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.itemWeight).isNull()
        with(row.productOrOptionData.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(ITEM_WEIGHT)
            assertThat(value).isEqualTo("3.0")
        }
    }

    @Test
    fun `still hard-fails item weight without a unit when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            configure = {
                setSellingMethod(SellingMethod.BY_THE_CASE)
                itemWeight = 3.0
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.weight_value_with_no_units"),
        )
        assertThat(row.productOrOptionData.itemWeight).isEqualTo(3.0)
        assertThat(row.productOrOptionData.invalidOptionalCells).isEmpty()
    }

    @ParameterizedTest
    @CsvSource(
        "import-token, , import-token, false",
        "other-token, , import-token, true",
        ", , import-token, true",
        "import-token, other-token, import-token, true",
        "import-token, , , true",
    )
    fun `only allows a product name collision with the same create token`(
        storedToken: String?,
        secondProductToken: String?,
        incomingToken: String?,
        expectsCollision: Boolean,
    ) {
        val importLogger = RecordingImportLogger()
        val name = "Vanilla Candle"
        val productBuilder = productBuilderProvider.get().setName(name)
        if (storedToken != null) {
            productBuilder.setIdempotenceToken(storedToken)
        }
        productBuilder.build(brandToken)
        if (secondProductToken != null) {
            productBuilderProvider.get().setName(name).setIdempotenceToken(secondProductToken).build(brandToken)
        }
        val row = newRow(name = name, configure = { createIdempotenceToken = incomingToken })

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isEqualTo(expectsCollision)
        val expectedErrorKeys = if (expectsCollision) listOf("xlsx_bulk_uploader.error.product_name_exists") else listOf()
        assertThat(importLogger.rowErrors.map { (_, error) -> error.key }).containsExactlyElementsOf(expectedErrorKeys)
    }

    @Test
    fun `allows a product name collision when updating the existing product`() {
        val importLogger = RecordingImportLogger()
        val existingProduct = productBuilderProvider.get().setName("Vanilla Candle").build(brandToken)
        val row = newRow(
            name = "Vanilla Candle",
            existingProduct = Product(token = existingProduct.token, brandToken = brandToken.id),
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @ParameterizedTest
    @CsvSource(
        "N41_LINESHEET, true, new-pass, true",
        "N41_LINESHEET, true, , true",
        "N41_LINESHEET, false, new-pass, true",
        "N41_LINESHEET, true, original-pass, false",
        "FAIRE_LINESHEET, true, new-pass, false",
        "FAIRE_LINESHEET, true, , false",
    )
    fun `checks N41 names across preorder states without blocking same-job retries`(
        linesheetType: LinesheetConfigType,
        existingPreorderable: Boolean,
        createToken: String?,
        expectsCollision: Boolean,
    ) {
        val name = "Vanilla Candle"
        val builder = productBuilderProvider.get().setName(name).setIdempotenceToken("original-pass")
        if (existingPreorderable) {
            builder.makePreorderable()
        }
        builder.build(brandToken)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            name = name,
            configure = { createIdempotenceToken = createToken },
        ).copy(linesheetType = linesheetType)

        assertThat(validate(listOf(row), importLogger)).isEqualTo(expectsCollision)
        val expectedErrors = if (expectsCollision) {
            listOf(listOf(row) to stringTranslator.getError("xlsx_bulk_uploader.error.product_name_exists"))
        } else {
            listOf()
        }
        assertThat(importLogger.rowErrors).containsExactlyElementsOf(expectedErrors)
    }

    @Test
    fun `allows an N41 retry when both preorder states have the same product name`() {
        productBuilderProvider.get().setName(EXISTING_PRODUCT_NAME)
            .setIdempotenceToken(RETRY_CREATE_TOKEN)
            .makePreorderable()
            .build(brandToken)
        productBuilderProvider.get().setName(EXISTING_PRODUCT_NAME).build(brandToken)
        val importLogger = RecordingImportLogger()
        val row = newRow(
            name = EXISTING_PRODUCT_NAME,
            configure = { createIdempotenceToken = RETRY_CREATE_TOKEN },
        ).copy(linesheetType = N41_LINESHEET)

        assertThat(validate(listOf(row), importLogger)).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `logs error when made in country is inconsistent across a product's rows`() {
        val importLogger = RecordingImportLogger()
        val rows = listOf(
            newRow(name = "Leggings", minOrderQuantity = 12, configure = { madeInCountry = Country.USA }),
            newRow(name = "Leggings", minOrderQuantity = 12, configure = { madeInCountry = Country.CAN }),
            newRow(name = "Leggings", minOrderQuantity = 12, configure = { madeInCountry = null }),
        )

        val hasErrors = validate(rows, importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            rows to stringTranslator.getError(
                "xlsx_bulk_uploader.error.inconsistent_product_fields",
                stringTranslator.get("xlsx_bulk_uploader.made_in_country_header"),
            ),
        )
    }

    @Test
    fun `logs error when a date field is outside the valid range`() {
        val importLogger = RecordingImportLogger()
        val row = newRow(
            configure = {
                shipByStartDate = DateTime(1900, 1, 1, 0, 0)
                shipByEndDate = DateTime(2016, 1, 10, 0, 0)
                orderByDate = DateTime(1900, 1, 1, 0, 0)
                restockDate = DateTime(3625, 1, 1, 0, 0)
            },
        )

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).contains(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.incorrect_product_date_fields",
                stringTranslator.concatenateListWithAnd(
                    listOf(
                        stringTranslator.get("xlsx_bulk_uploader.ship_by_header"),
                        stringTranslator.get("xlsx_bulk_uploader.order_by_header"),
                        stringTranslator.get("xlsx_bulk_uploader.restock_date_header"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `only runs validators applicable to the given import type`() {
        val bulkUploaderLogger = RecordingImportLogger()
        val validationOnlyLogger = RecordingImportLogger()
        // MandatoryColumnsForVbsValidator (VALIDATION_ONLY only) requires a description, unlike
        // MandatoryColumnsValidator (BULK_UPLOADER only), which does not.
        val bulkUploaderRow = newRow()
        val validationOnlyRow = newRow()

        val bulkUploaderHasErrors = validate(listOf(bulkUploaderRow), bulkUploaderLogger, importType = BULK_UPLOADER)
        val validationOnlyHasErrors = validate(
            listOf(validationOnlyRow),
            validationOnlyLogger,
            importType = VALIDATION_ONLY,
        )

        assertThat(bulkUploaderHasErrors).isFalse()
        assertThat(bulkUploaderLogger.rowErrors).isEmpty()

        assertThat(validationOnlyHasErrors).isTrue()
        assertThat(validationOnlyLogger.rowErrors).contains(
            listOf(validationOnlyRow) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.missing_required_field",
                stringTranslator.get("xlsx_bulk_uploader.description_header"),
            ),
        )

        // Conversely, MandatoryColumnsValidator (BULK_UPLOADER only) requires the customization MOQ
        // to be filled in when hasCustomization is set, unlike MandatoryColumnsForVbsValidator, which
        // never checks it. A row that satisfies every VBS-only rule but violates only that
        // BULK_UPLOADER-only rule must produce no error under VALIDATION_ONLY, proving
        // MandatoryColumnsValidator is correctly excluded rather than passing coincidentally.
        val bulkUploaderOnlyViolationLogger = RecordingImportLogger()
        val bulkUploaderOnlyViolationRow = newRow(
            configure = {
                description = "Has furry collar"
                hasCustomization = true
                updateCustomizationGroup(0) { copy(name = CUSTOM_FIELD_NAME) }
            },
        )

        val bulkUploaderOnlyViolationHasErrors = validate(
            listOf(bulkUploaderOnlyViolationRow),
            bulkUploaderOnlyViolationLogger,
            importType = VALIDATION_ONLY,
        )

        assertThat(bulkUploaderOnlyViolationHasErrors).isFalse()
        assertThat(bulkUploaderOnlyViolationLogger.rowErrors).isEmpty()
    }

    @Test
    fun `logs error on the customization MOQ column when it is not a multiple of the case size`() {
        val importLogger = RecordingImportLogger()
        val row = customizableRow(caseQuantity = 6, customizationMoq = 10)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).containsExactly(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.customization_moq_not_multiple_of_case_size",
                mapOf(
                    "moqHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
                    "caseSizeHeader" to stringTranslator.get("xlsx_bulk_uploader.case_size_header"),
                    "caseSize" to "6",
                ),
            ).copy(columnIdentifier = CUSTOMIZATION_MOQ.name),
        )
        assertThat(importLogger.rowErrors.single().second.code).isEqualTo(CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE)
    }

    @Test
    fun `accepts a customization MOQ that is a multiple of the case size`() {
        val importLogger = RecordingImportLogger()
        val row = customizableRow(caseQuantity = 6, customizationMoq = 12)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `accepts a blank customization MOQ when the customization columns are on`() {
        val importLogger = RecordingImportLogger()
        val row = customizableRow(caseQuantity = 6, customizationMoq = null)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `logs error on the customization MOQ column when a required customization MOQ differs from the product MOQ`() {
        val importLogger = RecordingImportLogger()
        val row = customizableRow(caseQuantity = 6, customizationMoq = 12, customizationInputRequired = true)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isTrue()
        assertThat(importLogger.rowErrors).containsExactly(
            listOf(row) to stringTranslator.getError(
                "xlsx_bulk_uploader.error.customization_required_moq_mismatch",
                mapOf(
                    "moqHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
                    "productMoqHeader" to stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
                    "requiredHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_input_required_header"),
                ),
            ).copy(columnIdentifier = CUSTOMIZATION_MOQ.name),
        )
        assertThat(importLogger.rowErrors.single().second.code).isEqualTo(CUSTOMIZATION_REQUIRED_MOQ_MISMATCH)
    }

    @Test
    fun `accepts a required customization MOQ equal to the product MOQ`() {
        val importLogger = RecordingImportLogger()
        val row = customizableRow(caseQuantity = 6, customizationMoq = 18, customizationInputRequired = true)

        val hasErrors = validate(listOf(row), importLogger)

        assertThat(hasErrors).isFalse()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    private fun customizableRow(
        caseQuantity: Int,
        customizationMoq: Int?,
        customizationInputRequired: Boolean? = null,
    ): ProductOrOptionDataRow {
        return newRow(
            caseQuantity = caseQuantity,
            configure = {
                hasCustomization = true
                updateCustomizationGroup(0) { copy(name = CUSTOM_FIELD_NAME) }
                customizationMOQ = customizationMoq
                this.customizationInputRequired = customizationInputRequired
            },
        )
    }

    private fun validate(
        rows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        importType: BulkProductImportRun.ImportType = BULK_UPLOADER,
    ): Boolean {
        return inBrandScope {
            applier.validate(
                brandToken = brandToken,
                productOrOptionDataList = rows.map { it.productOrOptionData },
                productOrOptionDataRows = rows,
                importLogger = importLogger,
                importRunType = importType,
            )
        }
    }

    private fun rowMissingNameSellingMethodAndMinimumOrderQuantity(): ProductOrOptionDataRow {
        return newRow(name = "", minOrderQuantity = null, configure = { setSellingMethod(null) })
    }

    private fun missingRequiredFieldsError(vararg headerKeys: String): BulkImportError {
        return stringTranslator.getError(
            "xlsx_bulk_uploader.error.missing_required_field",
            headerKeys.joinToString(", ") { stringTranslator.get(it) },
        )
    }

    private fun <T> inBrandScope(block: () -> T): T {
        return actionScoper.with(mapOf()) {
            block()
        }
    }

    private fun newRow(
        rowNumber: Int = 1,
        name: String? = "Test Product",
        status: ProductOrOptionStatus? = ProductOrOptionStatus.DRAFT,
        caseQuantity: Int? = 6,
        minOrderQuantity: Int? = 18,
        minOrderQuantityType: MinOrderQuantityType? = MinOrderQuantityType.CASE_PACK,
        existingProduct: Product? = null,
        configure: ProductOrOptionData.() -> Unit = {},
    ): ProductOrOptionDataRow {
        val data = ProductOrOptionData(
            brandToken = brandToken,
            name = name,
            status = status,
            productType = "Blanket",
            caseQuantity = caseQuantity,
            minOrderQuantity = minOrderQuantity,
            minOrderQuantityType = minOrderQuantityType,
            existingProduct = existingProduct,
        ).apply(configure)
        return ProductOrOptionDataRow(rowNumber = rowNumber, productOrOptionData = data, rowGroupHasErrors = false)
    }
}
