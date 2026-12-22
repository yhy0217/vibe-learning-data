package com.faire.catalogs.bulk_products.export_column_templates.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES_FOR_VALIDATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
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

internal class ValidationOnlyColumnExportTemplate @Inject constructor(
    private val settings: Settings,
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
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
            listOf(
                PRODUCT_NAME,
                PRODUCT_DESCRIPTION,
                PRODUCT_IMAGES_FOR_VALIDATION,
            ),
            maybeGetReducedVatColumn(),
            createLocalizedCurrencyPriceColumnIdentifierList(),
            getSellingMethodRedesignColumns(),
            listOf(
                OPTION_1_NAME,
                OPTION_1_VALUE,
                OPTION_2_NAME,
                OPTION_2_VALUE,
                OPTION_3_NAME,
                OPTION_3_VALUE,
                SKU,
                GTIN,
                PRODUCT_TYPE,
                STATUS_V2,
                MADE_IN_COUNTRY,
            ),
            createLocalizedCurrencyTesterPriceColumnIdentifierList(),
            listOf(
                USD_TESTER_PRICE,
            ),
            maybeGetApparelAttributeColumns(brandToken),
            listOf(
                PREORDERABLE,
                SHIP_BY_START_DATE,
                SHIP_BY_END_DATE,
                ORDER_BY_DATE,
            ),
        ).flatten()
    }

    private fun maybeGetApparelAttributeColumns(brandToken: Token<BRAND>?): List<ProductColumnIdentifier> {
        return if (brandToken != null) {
            listOf()
        } else {
            listOf(
                FABRIC_CONTENT,
                CARE_INSTRUCTIONS,
                SEASON,
                PRIMARY_OCCASION,
                SECONDARY_OCCASION,
                PRIMARY_AESTHETIC,
                SECONDARY_AESTHETIC,
                PRIMARY_FIT,
                SECONDARY_FIT,
            )
        }
    }
}
