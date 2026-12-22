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
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.CurrencyToColumns
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.priceCurrencyColumns
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_EXPORT
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.xlsx.columns.filters.ExportColumnFilters
import misk.scope.ActionScoped
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

private val logger = Logger.getLogger(BULK_PRODUCT_EXPORT)

/**
 * Abstract class representing the columns needed for a bulk import template.
 */
internal abstract class ExportColumnTemplate(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    private val settings: Settings,
) {
    /**
     * Retrieves a list of product column identifiers for the specified brand.
     *
     * @param brandToken The token representing the brand for which columns are to be retrieved.
     * @param columnFilters Optional filters to apply when retrieving the columns.
     * @return A list of product column identifiers.
     */
    abstract fun getColumns(
        brandToken: Token<BRAND>,
        columnFilters: ExportColumnFilters?,
    ): List<ProductColumnIdentifier>

    protected fun maybeGetReducedVatColumn(): List<ProductColumnIdentifier> {
        return when {
            getReducedTaxRatesForBrand().isEmpty() -> listOf()
            else -> listOf(REDUCED_TAX_RATE)
        }
    }

    /**
     * @return: List of wholesale price and retail price, with the first 2 is the primary currency set by brand,
     * and the remaining in the currency list except first 2
     */
    protected fun createLocalizedCurrencyPriceColumnIdentifierList(): List<ProductColumnIdentifier> {
        return getLocalizedCurrencyPriceColumns { listOf(it.wholesalePrice, it.retailPrice) }
    }

    protected fun getSellingMethodRedesignColumns(): List<ProductColumnIdentifier> {
        return listOf(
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
        )
    }

    protected fun createLocalizedCurrencyTesterPriceColumnIdentifierList(): List<ProductColumnIdentifier> {
        return getLocalizedCurrencyPriceColumns(
            brandCurrencyOnly = false,
        ) { listOf(it.testerPrice) }
    }

    protected fun getLocalizedCurrencyPriceColumns(
        brandCurrencyOnly: Boolean = false,
        selector: (CurrencyToColumns) -> List<ProductColumnIdentifier>,
    ): List<ProductColumnIdentifier> {
        val brandCurrency = bulkProductBrandCurrencyCalculator.get(useCountryCurrency = true)

        val brandCurrencyColumns = priceCurrencyColumns
            .filter { it.currencyUnit == brandCurrency }
            .flatMap { selector(it) }
        val nonBrandCurrencyColumns = priceCurrencyColumns
            .filter { it.currencyUnit != brandCurrency }
            .flatMap { selector(it) }

        return if (brandCurrencyOnly) {
            brandCurrencyColumns
        } else {
            brandCurrencyColumns + nonBrandCurrencyColumns
        }
    }

    protected fun localizedProductNameColumns(): List<ProductColumnIdentifier> {
        val orderedBrandCatalogLocales = getOrderedBrandCatalogLocalesOrNull()
            ?: return listOf(PRODUCT_NAME)

        return orderedBrandCatalogLocales.mapNotNull { localeKey ->
            val productColumnIdentifier = LocaleKeyToColumnIdentifierMapper
                .mapFromLocaleKeyToProductNameColumnIdentifier(localeKey)
            if (productColumnIdentifier == null) {
                logger.error("Cannot build localized product name column for unsupported locale $localeKey")
            }
            productColumnIdentifier
        }
    }

    protected fun getOrderedBrandCatalogLocalesOrNull(): List<LocaleKey>? {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return null

        val primaryLocale = localeKeyProvider.get()
        val catalogLocales = brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(brandToken) - primaryLocale

        val supportedLocalesToIndex = settings.get(LocalizationSetting.SUPPORTED_LOCALES)
            .withIndex()
            .associate { it.value to it.index }

        // LocaleKeyToColumnIdentifierMapper maps by language, so keeping one locale per language prevents duplicate
        // name and description columns. The brand's primary locale takes precedence, then the supported locale order.
        return (listOf(primaryLocale) + catalogLocales.sortedBy { supportedLocalesToIndex[it] })
            .distinctBy { it.language }
    }

    private fun getReducedTaxRatesForBrand(): List<ReducedTaxRate> {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return listOf()
        return internalBrandTaxRatesClient.getReducedRatesForBrand(brandToken)
    }
}
