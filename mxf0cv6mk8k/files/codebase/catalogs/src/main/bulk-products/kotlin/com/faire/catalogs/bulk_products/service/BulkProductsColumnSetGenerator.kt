package com.faire.catalogs.bulk_products.service

import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.PostActivationColumns
import com.faire.catalogs.bulk_products.export_column_templates.service.DefaultColumnsExportTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional

@Singleton
internal open class BulkProductsColumnSetGenerator @Inject constructor(
    stringTranslator: StringTranslator,
    productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
    productOrOptionStatusesConverter: ProductOrOptionStatusConverter,
    bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    actionScopedManuallySetBrandTokenForBulkUpload: ActionScoped<Optional<ManuallySetBrandTokenForBulkUpload>>,
    settings: Settings,
    productNameMaxLengthResolver: ProductNameMaxLengthResolver,
    keyColumnProvider: KeyColumnProvider,
    bulkProductCatalogCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    @PostActivationColumns
    postActivationColumnDefinitionBuilders: Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>>,
    defaultColumnsExportTemplate: DefaultColumnsExportTemplate,
    weightsAndDimsExportTemplate: WeightsAndDimsExportTemplate,
    fulfilledByFaireOutOfStockPreferencesResolver: FulfilledByFaireOutOfStockPreferencesResolver,
) : BrandBulkProductsColumnSetGenerator(
    stringTranslator,
    productOrOptionStatusTranslationProvider,
    productOrOptionStatusesConverter,
    bulkUploaderLocalizedStrings,
    localeKeyProvider,
    internalBrandTaxRatesClient,
    brandTokenProvider,
    actionScopedManuallySetBrandTokenForBulkUpload,
    settings,
    productNameMaxLengthResolver,
    keyColumnProvider,
    bulkProductCatalogCurrencyCalculator,
    postActivationColumnDefinitionBuilders,
    defaultColumnsExportTemplate,
    weightsAndDimsExportTemplate,
    fulfilledByFaireOutOfStockPreferencesResolver,
)
