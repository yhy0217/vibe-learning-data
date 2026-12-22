package com.faire.catalogs.bulk_products.validators.service

import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BrandCatalogCurrency
import com.faire.catalogs.bulk_products.service.BulkImportDraftFallback
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.PricesForCountry.Companion.BULK_UPLOAD_PRICE_GEO_CONSTRAINTS
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class BrandCurrencyValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val brandCatalogCurrencyProvider: ActionScoped<BrandCatalogCurrency>,
    private val geoSpecificPricing: GeoSpecificPricing,
    private val settings: Settings,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(BULK_UPLOADER, VALIDATION_ONLY)

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        if (!settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)) {
            return true
        }

        val rowsNeedingFallback = productOrOptionDataRows.filter { row ->
            needsDraftFallback(row.productOrOptionData)
        }
        if (rowsNeedingFallback.isEmpty()) {
            return true
        }

        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }
        val shouldConvertPublished = rowsNeedingFallback.any { row ->
            row.productOrOptionData.status != ProductOrOptionStatus.DRAFT
        }
        if (shouldConvertPublished) {
            BulkImportDraftFallback.markAsDraft(productOrOptionDataList)
        }

        val warning = BulkImportDraftIssueNotes.missingPricesWarning(
            stringTranslator,
            rowsNeedingFallback.map { it.productOrOptionData },
        )
        for (row in rowsNeedingFallback) {
            logger.logRowWarning(row, warning)
        }
        return true
    }

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData

        // Draft products, deleted rows, and existing prepacks may have incomplete pricing
        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        val isPrepack = productOrOptionData.getPrePackSizeValue(productVariationOptionNames) != null
        val isDraft = productOrOptionData.status == ProductOrOptionStatus.DRAFT
        val isDeleted = productOrOptionData.status == ProductOrOptionStatus.DELETED ||
            productOrOptionData.optionStatus == ProductOrOptionStatus.DELETED
        val isNew = productOrOptionData.existingProduct == null
        if (isDraft || isDeleted || (!isNew && isPrepack)) {
            return true
        }

        return validateShopCurrencyPriceOrUsd(productOrOptionDataRow, logger)
    }

    private fun validateShopCurrencyPriceOrUsd(
        productOrOptionDataRow: ProductOrOptionDataRow,
        logger: ImportLogger,
    ): Boolean {
        if (!isMissingPrices(productOrOptionDataRow.productOrOptionData)) {
            return true
        }

        val brandCatalogCurrencyUnit = brandCatalogCurrencyProvider.get().currencyUnit
        logger.logRowError(
            row = productOrOptionDataRow,
            error = stringTranslator.getError(
                "xlsx_bulk_uploader.error.missing_mandatory_prices_shop_currency",
                brandCatalogCurrencyUnit.code,
            ),
        )
        return false
    }

    private fun needsDraftFallback(productOrOptionData: ProductOrOptionData): Boolean {
        if (productOrOptionData.optionStatus == ProductOrOptionStatus.DELETED) {
            return false
        }
        if (productOrOptionData.status != ProductOrOptionStatus.DRAFT) {
            val resolvedLifecycle = productOrOptionData.status?.toLifecycleState()
                ?: productOrOptionData.existingProduct?.lifecycleState
                ?: PUBLISHED
            if (resolvedLifecycle != PUBLISHED && resolvedLifecycle != UNPUBLISHED) {
                return false
            }
        }

        val isPrepack = productOrOptionData.getPrePackSizeValue(productVariationOptionNamesProvider.get()) != null
        if (isPrepack) {
            return productOrOptionData.existingProduct == null && isMissingPrices(productOrOptionData)
        }
        return isMissingPrices(productOrOptionData) ||
            (productOrOptionData.status != ProductOrOptionStatus.DRAFT && hasOneSidedPrice(productOrOptionData))
    }

    private fun isMissingPrices(productOrOptionData: ProductOrOptionData): Boolean {
        val shopCurrencyPriceGeoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(
            brandCatalogCurrencyProvider.get().currencyUnit,
        )
        val hasShopCurrencyPrice = shopCurrencyPriceGeoConstraint in BULK_UPLOAD_PRICE_GEO_CONSTRAINTS &&
            productOrOptionData.getPricesForCountry(shopCurrencyPriceGeoConstraint).hasAnyPrice()
        return !hasShopCurrencyPrice && !productOrOptionData.getPricesForCountry(USA_PRICE_GEOCONSTRAINT).hasAnyPrice()
    }

    private fun hasOneSidedPrice(productOrOptionData: ProductOrOptionData): Boolean {
        return BULK_UPLOAD_PRICE_GEO_CONSTRAINTS.any { productOrOptionData.getPricesForCountry(it).isOneSided() }
    }
}
