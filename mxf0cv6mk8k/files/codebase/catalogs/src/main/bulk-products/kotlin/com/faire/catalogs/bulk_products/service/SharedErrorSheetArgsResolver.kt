package com.faire.catalogs.bulk_products.service

import com.faire.address.PriceGeoConstraints
import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride.SheetArg
import com.faire.catalogs.bulk_products.service.PricesForCountry
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.nullIfEmpty
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionPriceConstraints
import com.faire.proto.data.FaireMoney
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.taxes.TariffCodeValidator
import com.faire.xlsx.columns.EditablePriceColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class SharedErrorSheetArgsResolver @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val productOptionPriceConstraints: ProductOptionPriceConstraints,
    private val tariffCodeValidator: TariffCodeValidator,
) {
    fun resolve(sheetArg: SheetArg, rows: List<ProductOrOptionDataRow>): List<Any>? {
        val rowData = rows.map { it.productOrOptionData }
        return when (sheetArg) {
            SheetArg.TARIFF_CODE ->
                rejectedTariffCodes(rowData).ifEmpty { null }?.let { listOf(it.joinToString(", "), it.size) }
            SheetArg.NON_POSITIVE_WHOLESALE_PRICE_COLUMN ->
                nonPositivePriceHeader(rowData, PricesForCountry::wholesalePrice, PriceColumns::wholesaleHeaderKey)
            SheetArg.NON_POSITIVE_RETAIL_PRICE_COLUMN ->
                nonPositivePriceHeader(rowData, PricesForCountry::retailPrice, PriceColumns::retailHeaderKey)
            SheetArg.RETAIL_PRICE_OVER_MAX -> retailPriceOverMax(rowData)
        }
    }

    private fun rejectedTariffCodes(rowData: List<ProductOrOptionData>): List<String> {
        val tariffCodes = rowData.mapNotNull { it.tariffCode?.trim()?.nullIfEmpty() }
            .distinctBy { tariffCodeValidator.normalizeHs6Code(it) }
        return if (tariffCodes.size <= 1) tariffCodes else tariffCodeValidator.findInvalidCodes(tariffCodes)
    }

    private fun nonPositivePriceHeader(
        rowData: List<ProductOrOptionData>,
        price: (PricesForCountry) -> FaireMoney?,
        headerKey: (PriceColumns) -> String,
    ): List<Any>? {
        val columns = PriceColumns.entries.firstOrNull { columns ->
            rowData.any { data ->
                price(columns.pricesOf(data)).enteredAmountCents()?.let { cents -> cents <= 0 } == true
            }
        } ?: return null
        return listOf(stringTranslator.get(headerKey(columns)))
    }

    private fun retailPriceOverMax(rowData: List<ProductOrOptionData>): List<Any>? {
        val brandToken = rowData.firstNotNullOfOrNull { it.brandToken }
        for (columns in PriceColumns.entries) {
            val retailPriceCents = rowData.mapNotNull { columns.pricesOf(it).retailPrice.enteredAmountCents() }
            if (retailPriceCents.isEmpty()) continue
            val maxRetailPrice = maxRetailPriceOrNull(brandToken, columns.currency) ?: continue
            if (retailPriceCents.any { it > maxRetailPrice.amountCents!! }) {
                return listOf(
                    stringTranslator.get(columns.retailHeaderKey),
                    bulkUploaderLocalizedStrings.formatMaxRetailPrice(maxRetailPrice, columns.currency),
                )
            }
        }
        return null
    }

    private fun maxRetailPriceOrNull(brandToken: Token<BRAND>?, currency: CurrencyUnit): FaireMoney? = try {
        productOptionPriceConstraints.getMaxRetailPrice(brandToken, currency)
    } catch (apiException: ApiException) {
        logger.warn(apiException, "No max retail price for $currency, keeping the catalogs message")
        null
    }

    private fun FaireMoney?.enteredAmountCents(): Long? = this?.takeIf { it != EditablePriceColumn.BLANK }?.amountCents

    private enum class PriceColumns(
        val priceGeoConstraint: PriceGeoConstraint,
        val currency: CurrencyUnit,
        val wholesaleHeaderKey: String,
        val retailHeaderKey: String,
    ) {
        USD(
            PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT,
            CurrencyUnit.USD,
            "xlsx_bulk_uploader.usd_wholesale_price_header",
            "xlsx_bulk_uploader.usd_retail_price_header",
        ),
        CAD(
            PriceGeoConstraints.CAN_PRICE_GEOCONSTRAINT,
            CurrencyUnit.CAD,
            "xlsx_bulk_uploader.cad_wholesale_price_header",
            "xlsx_bulk_uploader.cad_retail_price_header",
        ),
        GBP(
            PriceGeoConstraints.GBR_PRICE_GEOCONSTRAINT,
            CurrencyUnit.GBP,
            "xlsx_bulk_uploader.gbr_wholesale_price_header",
            "xlsx_bulk_uploader.gbr_retail_price_header",
        ),
        EUR(
            PriceGeoConstraints.EU_PRICE_GEOCONSTRAINT,
            CurrencyUnit.EUR,
            "xlsx_bulk_uploader.eur_wholesale_price_header",
            "xlsx_bulk_uploader.eur_retail_price_header",
        ),
        AUD(
            PriceGeoConstraints.AUS_PRICE_GEOCONSTRAINT,
            CurrencyUnit.AUD,
            "xlsx_bulk_uploader.aud_wholesale_price_header",
            "xlsx_bulk_uploader.aud_retail_price_header",
        ),
        ;

        fun pricesOf(rowData: ProductOrOptionData): PricesForCountry = rowData.getPricesForCountry(priceGeoConstraint)
    }
}
