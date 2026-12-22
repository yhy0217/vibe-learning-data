package com.faire.catalogs.bulk_products

import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.export_column_templates.service.DefaultColumnsExportTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.settings.CoreInternationalSettings
import com.faire.settings.ProductEditorSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import java.util.Optional

internal object BulkImportSheetTestSupport {
    fun bulkUploaderLocalizedStrings(): BulkUploaderLocalizedStrings {
        return mockk(relaxed = true) {
            every { getProducts(any()) } returns "Products"
        }
    }

    fun keyColumnProvider(): KeyColumnProvider {
        val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
            every { get() } returns LocaleKey.ENGLISH
        }
        return KeyColumnProvider(localeKeyProvider = localeKeyProvider)
    }

    fun columnSetGeneratorProvider(): ColumnSetGeneratorProvider {
        val generator = bulkProductsColumnSetGenerator()
        val provider = mockk<ColumnSetGeneratorProvider>()
        every { provider.get(any()) } returns generator
        return provider
    }

    private fun bulkProductsColumnSetGenerator(): BulkProductsColumnSetGenerator {
        val brandToken: Token<BRAND> = Token.generate()
        val stringTranslator: StringTranslator = mockk(relaxed = true)
        val localeKeyProvider: ActionScoped<LocaleKey> = mockk(relaxed = true) {
            every { get() } returns LocaleKey.ENGLISH
        }
        val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>> = mockk(relaxed = true) {
            every { getIfInScope() } returns Optional.of(brandToken)
        }
        val settings: Settings = mockk(relaxed = true) {
            every {
                get(
                    any<Token<BRAND>>(),
                    any<TypedFeatureSetting<Boolean, Token<BRAND>>>(),
                )
            } returns false
            every { get(CoreInternationalSettings.SUPPORTED_COUNTRIES) } returns listOf()
            every { get(ProductEditorSetting.OFAC_SANCTIONED_COUNTRIES_MADE_IN) } returns setOf()
        }
        val keyColumnProvider: KeyColumnProvider = mockk(relaxed = true) {
            every { get() } returns PRODUCT_NAME
            every { getFallback() } returns PRODUCT_NAME
        }
        val postActivationColumnDefinitionBuilders:
            Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>> = mapOf()

        every { stringTranslator.get(any<String>()) } returns "translated"
        every { stringTranslator.get(any<String>(), any<Any>()) } returns "translated"
        every { stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "USD") } returns "Tester Price (USD)"
        every { stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader") } returns "Mandatory"
        every { stringTranslator.get("xlsx_bulk_uploader.optional_subheader") } returns "Optional"
        every { stringTranslator.get("xlsx_bulk_uploader.product_name_header_english") } returns "Product Name (English)"

        return BulkProductsColumnSetGenerator(
            stringTranslator = stringTranslator,
            productOrOptionStatusTranslationProvider = mockk(relaxed = true),
            productOrOptionStatusesConverter = mockk(relaxed = true),
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings(),
            localeKeyProvider = localeKeyProvider,
            internalBrandTaxRatesClient = mockk<InternalBrandTaxRatesClient>(relaxed = true) {
                every { getReducedRatesForBrand(any()) } returns listOf()
            },
            brandTokenProvider = brandTokenProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true) {
                every { getIfInScope() } returns Optional.empty()
            },
            settings = settings,
            productNameMaxLengthResolver = mockk {
                every { maxLength(any()) } returns PRODUCT_NAME_MAX_LENGTH
            },
            keyColumnProvider = keyColumnProvider,
            bulkProductCatalogCurrencyCalculator = mockk(relaxed = true),
            postActivationColumnDefinitionBuilders = postActivationColumnDefinitionBuilders,
            defaultColumnsExportTemplate = mockk<DefaultColumnsExportTemplate>(relaxed = true),
            weightsAndDimsExportTemplate = mockk<WeightsAndDimsExportTemplate>(relaxed = true),
            fulfilledByFaireOutOfStockPreferencesResolver = mockk(relaxed = true),
        )
    }
}
