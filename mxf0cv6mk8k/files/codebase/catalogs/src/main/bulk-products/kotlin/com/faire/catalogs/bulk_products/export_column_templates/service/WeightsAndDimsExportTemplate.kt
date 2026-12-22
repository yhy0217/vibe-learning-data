package com.faire.catalogs.bulk_products.export_column_templates.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.settings.Settings
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import misk.scope.ActionScoped
import java.util.Optional

internal class WeightsAndDimsExportTemplate @Inject constructor(
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    settings: Settings,
) : ExportColumnTemplate(
    localeKeyProvider,
    brandCatalogLocaleKeyProvider,
    brandTokenProvider,
    internalBrandTaxRatesClient,
    bulkProductBrandCurrencyCalculator,
    settings,
) {
    override fun getColumns(
        brandToken: Token<BRAND>,
        columnFilters: ExportColumnFilters?,
    ): List<ProductColumnIdentifier> {
        return listOf(
            localizedProductNameColumns(),
            listOf(
                SKU,
                OPTION_1_NAME,
                OPTION_1_VALUE,
                OPTION_2_NAME,
                OPTION_2_VALUE,
                OPTION_3_NAME,
                OPTION_3_VALUE,
                SELLING_METHOD,
                CASE_QUANTITY,
                MINIMUM_ORDER_QUANTITY,
                ITEM_WEIGHT,
                ITEM_WEIGHT_UNIT,
                ITEM_LENGTH,
                ITEM_WIDTH,
                ITEM_HEIGHT,
                ITEM_DIMENSIONS_UNIT,
                PACKAGED_WEIGHT,
                PACKAGED_WEIGHT_UNIT,
                PACKAGED_LENGTH,
                PACKAGED_WIDTH,
                PACKAGED_HEIGHT,
                PACKAGED_DIMENSIONS_UNIT,
                PRODUCT_TOKEN,
            ),
        ).flatten()
    }
}
