package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PER_STYLE_MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES_FOR_VALIDATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.export_column_templates.service.DefaultColumnsExportTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.catalogs.bulk_products.service.BulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.DeprecatedColumnException
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusConverter
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusTranslationProvider
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import com.faire.xlsx.columns.BulkImportTemplateType
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.Optional

private const val MANDATORY = "Mandatory"
private const val OPTIONAL = "Optional"
private const val STYLE_CODE_HEADER = "Style Code (Read Only)"
private const val MXN_WHOLESALE_DESCRIPTION = "MXN wholesale description"
private const val MXN_RETAIL_DESCRIPTION = "MXN retail description"
private const val PRICING_POLICY_WHOLESALE_DESCRIPTION = "Pricing policy wholesale description"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsColumnSetGeneratorTest {

    private val brandToken: Token<BRAND> = Token.generate()

    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider = mockk(relaxed = true)
    private val productOrOptionStatusesConverter: ProductOrOptionStatusConverter = mockk(relaxed = true)
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings = mockk(relaxed = true)
    private val localeKeyProvider: ActionScoped<LocaleKey> = mockk(relaxed = true)
    private val brandReducedRateManager: InternalBrandTaxRatesClient = mockk(relaxed = true)
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>> = mockk(relaxed = true)
    private val actionScopedManuallySetBrandTokenForBulkUpload:
        ActionScoped<Optional<ManuallySetBrandTokenForBulkUpload>> = mockk(relaxed = true)
    private val settings: Settings = mockk(relaxed = true)
    private val productNameMaxLengthResolver: ProductNameMaxLengthResolver = mockk()
    private val keyColumnProvider: KeyColumnProvider = mockk(relaxed = true)
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator = mockk(relaxed = true)
    private val postActivationColumnDefinitionBuilders: Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>> =
        mapOf()
    private val defaultColumnsExportTemplate: DefaultColumnsExportTemplate = mockk(relaxed = true)
    private val weightsAndDimsExportTemplate: WeightsAndDimsExportTemplate = mockk(relaxed = true)

    init {
        every { stringTranslator.get(any<String>()) } returns "translated"
        every { stringTranslator.get(any<String>(), any<Any>()) } returns "translated"
        every { stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader") } returns MANDATORY
        every { stringTranslator.get("xlsx_bulk_uploader.optional_subheader") } returns OPTIONAL
        every { brandTokenProvider.getIfInScope() } returns Optional.of(brandToken)
        every { actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope() } returns Optional.empty()
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        every { brandReducedRateManager.getReducedRatesForBrand(any()) } returns listOf()
        every { keyColumnProvider.getFallback() } returns PRODUCT_NAME_ENGLISH
        every { productNameMaxLengthResolver.maxLength(any()) } returns NAME_MAX_LENGTH
        every {
            settings.get(
                any<Token<BRAND>>(),
                any<TypedFeatureSetting<Boolean, Token<BRAND>>>(),
            )
        } returns false
    }

    private fun buildGenerator(): BulkProductsColumnSetGenerator {
        return BulkProductsColumnSetGenerator(
            stringTranslator = stringTranslator,
            productOrOptionStatusTranslationProvider = productOrOptionStatusTranslationProvider,
            productOrOptionStatusesConverter = productOrOptionStatusesConverter,
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            localeKeyProvider = localeKeyProvider,
            internalBrandTaxRatesClient = brandReducedRateManager,
            brandTokenProvider = brandTokenProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = actionScopedManuallySetBrandTokenForBulkUpload,
            settings = settings,
            productNameMaxLengthResolver = productNameMaxLengthResolver,
            keyColumnProvider = keyColumnProvider,
            bulkProductCatalogCurrencyCalculator = bulkProductBrandCurrencyCalculator,
            postActivationColumnDefinitionBuilders = postActivationColumnDefinitionBuilders,
            defaultColumnsExportTemplate = defaultColumnsExportTemplate,
            weightsAndDimsExportTemplate = weightsAndDimsExportTemplate,
            fulfilledByFaireOutOfStockPreferencesResolver = mockk(relaxed = true),
        )
    }

    @Test
    fun `STYLE_CODE is imported as a read-only column under its own header`() {
        every { stringTranslator.get("xlsx_bulk_uploader.style_code_header") } returns STYLE_CODE_HEADER

        val columnDefinitions = buildGenerator().generateForImporting(listOf(STYLE_CODE.value))

        with(columnDefinitions.single()) {
            assertThat(identifier).isEqualTo(STYLE_CODE)
            assertThat(isReadOnly).isTrue()
            assertThat(displayName).isEqualTo(STYLE_CODE_HEADER)
        }
    }

    @Test
    fun `PRODUCT_NAME_ENGLISH is marked Mandatory when it is the brand key column`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        val generator = buildGenerator()

        val sheetValues = generator.getColumnDefinitionSheetValues(PRODUCT_NAME_ENGLISH, brandToken)

        assertThat(sheetValues.mandatoryOrOptionalText).isEqualTo(MANDATORY)
    }

    @Test
    fun `PRODUCT_NAME_FRENCH is marked Optional when EN is the brand key column`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        val generator = buildGenerator()

        val sheetValues = generator.getColumnDefinitionSheetValues(PRODUCT_NAME_FRENCH, brandToken)

        assertThat(sheetValues.mandatoryOrOptionalText).isEqualTo(OPTIONAL)
    }

    @Test
    fun `PRODUCT_NAME_FRENCH is marked Mandatory when FR is the brand key column`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_FRENCH
        val generator = buildGenerator()

        val sheetValues = generator.getColumnDefinitionSheetValues(PRODUCT_NAME_FRENCH, brandToken)

        assertThat(sheetValues.mandatoryOrOptionalText).isEqualTo(MANDATORY)
    }

    @Test
    fun `PRODUCT_NAME_ENGLISH is marked Optional when FR is the brand key column`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_FRENCH
        every { keyColumnProvider.getFallback() } returns PRODUCT_NAME_FRENCH
        val generator = buildGenerator()

        val sheetValues = generator.getColumnDefinitionSheetValues(PRODUCT_NAME_ENGLISH, brandToken)

        assertThat(sheetValues.mandatoryOrOptionalText).isEqualTo(OPTIONAL)
    }

    @Test
    fun `Polish name and description columns produce sheet values`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_NAME_POLISH, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_DESCRIPTION_POLISH, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
    }

    @Test
    fun `USD-brand marks USD price columns Mandatory and other currencies Optional`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        every { bulkProductBrandCurrencyCalculator.get() } returns CurrencyUnit.USD
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(USD_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(USD_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(EUR_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(EUR_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(CAD_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(GBP_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
    }

    @Test
    fun `EUR-brand marks EUR price columns Mandatory and other currencies Optional`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_FRENCH
        every { bulkProductBrandCurrencyCalculator.get() } returns CurrencyUnit.EUR
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(EUR_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(EUR_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(USD_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(CAD_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(GBP_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
    }

    @Test
    fun `MXN-brand marks MXN price columns Mandatory and other currencies Optional`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        every { bulkProductBrandCurrencyCalculator.get() } returns CurrencyUnit.of("MXN")
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(MXN_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(MXN_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(MANDATORY)
        assertThat(generator.getColumnDefinitionSheetValues(USD_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(EUR_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(CAD_PRICE_WHOLESALE, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
        assertThat(generator.getColumnDefinitionSheetValues(GBP_PRICE_RETAIL, brandToken).mandatoryOrOptionalText)
            .isEqualTo(OPTIONAL)
    }

    @Test
    fun `MXN-brand gets MXN-specific descriptions for MXN price columns`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        every { bulkProductBrandCurrencyCalculator.get() } returns CurrencyUnit.of("MXN")
        every { stringTranslator.get("xlsx_bulk_uploader.mxn_wholesale_description") } returns MXN_WHOLESALE_DESCRIPTION
        every { stringTranslator.get("xlsx_bulk_uploader.mxn_retail_description") } returns MXN_RETAIL_DESCRIPTION
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(MXN_PRICE_WHOLESALE, brandToken).descriptionText)
            .isEqualTo(MXN_WHOLESALE_DESCRIPTION)
        assertThat(generator.getColumnDefinitionSheetValues(MXN_PRICE_RETAIL, brandToken).descriptionText)
            .isEqualTo(MXN_RETAIL_DESCRIPTION)
    }

    @Test
    fun `USD-brand keeps pricing policy description for USD price columns`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        every { bulkProductBrandCurrencyCalculator.get() } returns CurrencyUnit.USD
        every {
            stringTranslator.get("xlsx_bulk_uploader.pricing_policy_awareness_wholesale_description")
        } returns PRICING_POLICY_WHOLESALE_DESCRIPTION
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(USD_PRICE_WHOLESALE, brandToken).descriptionText)
            .isEqualTo(PRICING_POLICY_WHOLESALE_DESCRIPTION)
    }

    @Test
    fun `PRODUCT_NAME max length uses export brandToken when action scope is empty`() {
        every { brandTokenProvider.getIfInScope() } returns Optional.empty()
        every { productNameMaxLengthResolver.maxLength(null) } returns ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH
        every { productNameMaxLengthResolver.maxLength(brandToken) } returns NAME_MAX_LENGTH
        every {
            defaultColumnsExportTemplate.getColumns(any(), any())
        } returns listOf(PRODUCT_NAME)
        val generator = buildGenerator()

        val columns = generator.generateColumnsForExporting(
            brandToken = brandToken,
            exportColumnFilters = ExportColumnFilters(taxonomyTypes = null),
            exportTemplateType = BulkImportTemplateType.DEFAULT,
        )

        assertThat((columns.single() as EditableStringColumn<*>).maxValueLength).isEqualTo(NAME_MAX_LENGTH)
    }

    @Test
    fun `PRODUCT_NAME max length uses manually set brand token when action scope and filters have none`() {
        every { brandTokenProvider.getIfInScope() } returns Optional.empty()
        every { actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope() } returns Optional.of(
            ManuallySetBrandTokenForBulkUpload(token = brandToken),
        )
        every { productNameMaxLengthResolver.maxLength(null) } returns ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH
        every { productNameMaxLengthResolver.maxLength(brandToken) } returns NAME_MAX_LENGTH
        val generator = buildGenerator()

        val column = generator.getColumnDefinitionForColumnIdentifier(
            identifier = PRODUCT_NAME,
            columnIndex = 0,
            exportColumnFilters = null,
        ) as EditableStringColumn<*>

        assertThat(column.maxValueLength).isEqualTo(NAME_MAX_LENGTH)
    }

    @Test
    fun `generateColumnsForExporting does not produce a BEST_SELLER column`() {
        every { keyColumnProvider.get() } returns PRODUCT_NAME_ENGLISH
        every {
            defaultColumnsExportTemplate.getColumns(any(), any())
        } returns listOf(PRODUCT_NAME_ENGLISH, USD_PRICE_WHOLESALE)
        val generator = buildGenerator()

        val columns = generator.generateColumnsForExporting(
            brandToken = brandToken,
            exportColumnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
            exportTemplateType = BulkImportTemplateType.DEFAULT,
        )

        assertThat(columns.map { it.identifier }).doesNotContain(BEST_SELLER)
    }

    @Test
    fun `spreadsheets with old PER_STYLE_MIN_ORDER_QUANTITY column are rejected`() {
        val generator = buildGenerator()

        assertThatThrownBy {
            generator.getColumnDefinitionForColumnIdentifier(
                identifier = PER_STYLE_MINIMUM_ORDER_QUANTITY,
                columnIndex = 0,
                exportColumnFilters = null,
            )
        }.isInstanceOf<DeprecatedColumnException>()
    }

    @Test
    fun `PRODUCT_IMAGES keeps the current column text when LLM bulk upload is off even when core improvements are on`() {
        translateToKeys()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_IMAGES, brandToken)).isEqualTo(
            ColumnDefinitionSheetValues(
                descriptionText = "xlsx_bulk_uploader.product_images_description",
                validValuesText = "xlsx_bulk_uploader.product_images_valid_values",
                mandatoryOrOptionalText = "xlsx_bulk_uploader.product_images_mandatory_one_row_subheader",
                canDifferAcrossOptionsText = "xlsx_bulk_uploader.product_images_values_may_differ",
                exampleText = "xlsx_bulk_uploader.product_images_example",
            ),
        )
    }

    @Test
    fun `PRODUCT_IMAGES stays Mandatory with the current column text when core improvements are off`() {
        translateToKeys()
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns true
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_IMAGES, brandToken).mandatoryOrOptionalText)
            .isEqualTo("xlsx_bulk_uploader.product_images_mandatory_one_row_subheader")
    }

    @Test
    fun `PRODUCT_IMAGES is marked Recommended with the new column text when LLM bulk upload and core improvements are on`() {
        translateToKeys()
        enableLlmBulkUploadImageCopy()
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_IMAGES, brandToken)).isEqualTo(
            ColumnDefinitionSheetValues(
                descriptionText = "xlsx_bulk_uploader.product_images_description_v2",
                validValuesText = "xlsx_bulk_uploader.product_images_valid_values_v2",
                mandatoryOrOptionalText = "xlsx_bulk_uploader.product_images_recommended_one_row_subheader",
                canDifferAcrossOptionsText = "xlsx_bulk_uploader.product_images_values_may_differ_v2",
                exampleText = "xlsx_bulk_uploader.product_images_example",
            ),
        )
    }

    @Test
    fun `OPTION_IMAGE keeps the current column text when LLM bulk upload is off even when core improvements are on`() {
        translateToKeys()
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(OPTION_IMAGE, brandToken)).isEqualTo(
            ColumnDefinitionSheetValues(
                descriptionText = "xlsx_bulk_uploader.option_image_description",
                validValuesText = "xlsx_bulk_uploader.image_valid_values",
                mandatoryOrOptionalText = "xlsx_bulk_uploader.optional_subheader",
                canDifferAcrossOptionsText = "xlsx_bulk_uploader.values_may_differ",
                exampleText = null,
            ),
        )
    }

    @Test
    fun `OPTION_IMAGE uses the new column text and stays Optional when LLM bulk upload and core improvements are on`() {
        translateToKeys()
        enableLlmBulkUploadImageCopy()
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(OPTION_IMAGE, brandToken)).isEqualTo(
            ColumnDefinitionSheetValues(
                descriptionText = "xlsx_bulk_uploader.option_image_description_v3",
                validValuesText = "xlsx_bulk_uploader.image_valid_values_v2",
                mandatoryOrOptionalText = "xlsx_bulk_uploader.optional_subheader",
                canDifferAcrossOptionsText = "xlsx_bulk_uploader.values_may_differ",
                exampleText = null,
            ),
        )
    }

    @Test
    fun `PRODUCT_IMAGES_FOR_VALIDATION keeps its column text when LLM bulk upload and core improvements are on`() {
        translateToKeys()
        enableLlmBulkUploadImageCopy()
        val generator = buildGenerator()

        assertThat(generator.getColumnDefinitionSheetValues(PRODUCT_IMAGES_FOR_VALIDATION, brandToken)).isEqualTo(
            ColumnDefinitionSheetValues(
                descriptionText = "xlsx_bulk_uploader.product_images_description",
                validValuesText = "xlsx_bulk_uploader.image_valid_values",
                mandatoryOrOptionalText = "xlsx_bulk_uploader.mandatory_one_row_subheader",
                canDifferAcrossOptionsText = "xlsx_bulk_uploader.values_may_differ",
                exampleText = "xlsx_bulk_uploader.product_images_example",
            ),
        )
    }

    private fun translateToKeys() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
    }

    private fun enableLlmBulkUploadImageCopy() {
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns true
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
    }
}
