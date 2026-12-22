package com.faire.catalogs.bulk_products.export_column_templates.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_REQUIRED
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HAS_CUSTOMIZATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.FulfilledByFaireOutOfStockPreferencesResolver
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_EXPORT
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.settings.Settings
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional

private val logger = Logger.getLogger(BULK_PRODUCT_EXPORT)

@Singleton
internal class DefaultColumnsExportTemplate @Inject constructor(
    brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    settings: Settings,
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    private val shelfLifeColumnGate: ShelfLifeColumnGate,
    private val fulfilledByFaireOutOfStockPreferencesResolver: FulfilledByFaireOutOfStockPreferencesResolver,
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
                STATUS_V2,
                PRODUCT_TOKEN,
                PRODUCT_TYPE,
            ),
            localizedProductDescriptionColumns(),
            getSellingMethodRedesignColumns(),
            listOf(
                OPTION_STATUS,
                SKU,
                GTIN,
                FULFILLMENT_BARCODE,
            ),
            listOf(
                OPTION_1_NAME,
                OPTION_1_VALUE,
                OPTION_2_NAME,
                OPTION_2_VALUE,
                OPTION_3_NAME,
                OPTION_3_VALUE,
            ),
            maybeGetReducedVatColumn(),
            createLocalizedCurrencyPriceColumnIdentifierList(),
            listOf(OPTION_IMAGE),
            getOrderabilityColumns(),
            listOf(PRODUCT_IMAGES),
            getAttributeColumns(brandToken, columnFilters),
            listOf<ProductColumnIdentifier>(),
            createLocalizedCurrencyTesterPriceColumnIdentifierList(),
            listOf(
                CONTINUE_SELLING_OUT_OF_STOCK,
                ON_HAND_INVENTORY,
            ),
            listOfNotNull(
                FAIRE_MANAGED_ON_HAND.takeIf {
                    fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(brandToken)
                },
            ),
            listOf(
                ON_HAND_INVENTORY_ORIGINAL,
                RESTOCK_DATE,
                TARIFF_CODE,
            ),
            getCustomizationColumns(),
        ).flatten()
    }

    private fun getCustomizationColumns(): List<ProductColumnIdentifier> {
        val customizationChargeColumns = createLocalizedCurrencyCustomizationChargeColumnIdentifierList()
        return listOf(
            HAS_CUSTOMIZATION,
            CUSTOMIZATION_INPUT_REQUIRED,
            CUSTOMIZATION_INSTRUCTIONS,
            CUSTOMIZATION_MOQ,
        ) +
            customizationChargeColumns +
            CUSTOM_LEAD_TIME +
            CustomizationGroupColumns.identifiersInSheetOrder
    }

    private fun createLocalizedCurrencyCustomizationChargeColumnIdentifierList(): List<ProductColumnIdentifier> {
        return getLocalizedCurrencyPriceColumns(
            brandCurrencyOnly = false,
        ) { listOf(it.customizationCharge) }
    }

    private fun localizedProductDescriptionColumns(): List<ProductColumnIdentifier> {
        val orderedBrandCatalogLocales = getOrderedBrandCatalogLocalesOrNull()
            ?: return listOf(PRODUCT_DESCRIPTION)

        return orderedBrandCatalogLocales.mapNotNull { localeKey ->
            val productDescriptionColumnIdentifier = LocaleKeyToColumnIdentifierMapper
                .mapFromLocaleKeyToProductDescriptionColumnIdentifier(localeKey)
            if (productDescriptionColumnIdentifier == null) {
                logger.error("Cannot build localized product description column for unsupported locale $localeKey")
            }
            productDescriptionColumnIdentifier
        }
    }

    private fun getOrderabilityColumns(): List<ProductColumnIdentifier> {
        return listOf(
            ProductColumnIdentifier.PREORDERABLE,
            ProductColumnIdentifier.SHIP_BY_START_DATE,
            ProductColumnIdentifier.SHIP_BY_END_DATE,
            ProductColumnIdentifier.ORDER_BY_DATE,
            ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE,
        )
    }

    private fun getAttributeColumns(
        brandToken: Token<BRAND>?,
        columnFilters: ExportColumnFilters?,
    ): List<ProductColumnIdentifier> {
        return if (brandToken != null) {
            listOfNotNull(
                MADE_IN_COUNTRY,
                SHELF_LIFE_V2.takeIf { shelfLifeColumnGate.isEnabled(brandToken, columnFilters?.taxonomyTypes) },
            )
        } else {
            DEFAULT_ATTRIBUTE_COLUMNS
        }
    }

    companion object {
        val DEFAULT_ATTRIBUTE_COLUMNS = listOf(
            FABRIC_CONTENT,
            CARE_INSTRUCTIONS,
            SEASON,
            MADE_IN_COUNTRY,
            PRIMARY_OCCASION,
            PRIMARY_AESTHETIC,
            PRIMARY_FIT,
            SECONDARY_OCCASION,
            SECONDARY_AESTHETIC,
            SECONDARY_FIT,
        )
    }
}
