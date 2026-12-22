package com.faire.catalogs.bulk_products.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.money.CurrencyUnitConstants
import com.faire.core.money.moneyOf
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionPriceConstraints
import com.faire.product.ProductPriceSettings
import com.faire.product.ProductVariationHelper
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.FaireMoney
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val SEPARATOR = "|"

@Singleton
internal class BulkUploaderLocalizedStrings @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val sheetNames: BulkUploaderSheetNames,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val moneyFormatter: MoneyFormatter,
    private val currentUserEntityProvider: ActionScopedOptional<CurrentUserEntity>,
    private val productOptionPriceConstraints: ProductOptionPriceConstraints,
    private val productVariationHelper: ProductVariationHelper,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val settings: Settings,
) {

    fun getTrue(): String = stringTranslator.get("xlsx_bulk_uploader.editable_boolean_column.true_value")

    fun getFalse(): String = stringTranslator.get("xlsx_bulk_uploader.editable_boolean_column.false_value")

    fun getInstructions(): String = sheetNames.instructions()

    fun getTips(): String = sheetNames.tips()

    fun getProducts(localeKey: LocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession()): String =
        getTabName(sheetNames.productsBaseName(localeKey), localeKey)

    /** Names a tab [baseName] in [localeKey], with a "|Language" suffix when [localeKey] is not English. */
    fun getTabName(baseName: String, localeKey: LocaleKey): String {
        if (localeKey.language == LocaleKey.ENGLISH.language) {
            return baseName
        }

        val localizedLanguage = stringTranslator.getLanguageName(
            language = localeKey.language,
            localeKey = localeKey,
        ).capitalize()
        return BulkUploaderSheetNames.truncate("$baseName$SEPARATOR$localizedLanguage")
    }

    fun getDefinitions(): String = sheetNames.definitions()

    fun getExamples(): String = sheetNames.examples()

    fun getExampleTrueOrFalse(value: Boolean): String {
        val valueString = if (value) this.getTrue() else this.getFalse()
        return stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.prefix_singular") + " " + valueString
    }

    fun getExampleWithText(text: String): String {
        return stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.prefix_singular") + " " + text
    }

    fun getExampleMoney(value: Long, currencyUnit: CurrencyUnit): String {
        val moneyText = moneyFormatter.format(moneyOf(value, currencyUnit))
        return stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.prefix_singular") + " " + moneyText
    }

    fun getMoneyText(value: Long, currencyUnit: CurrencyUnit, localeKey: LocaleKey): String {
        return moneyFormatter.formatWithLocale(
            CurrencyLocaleKey.getCurrencyLocaleKeyFor(localeKey),
            moneyOf(value, currencyUnit),
            showCurrencySymbol = true,
            showCents = MoneyFormatter.ShowCents.ALWAYS,
        )
    }

    fun getSeeDataOptionsSheetMessage(): String {
        return stringTranslator.get(
            "xlsx_bulk_uploader.see_data_options_sheet",
            this.getDataOptions(),
        )
    }

    fun getSeeDataOptionsSheetMessageNoDropdown(): String {
        return stringTranslator.get(
            "xlsx_bulk_uploader.see_data_options_sheet_no_dropdown",
            this.getDataOptions(),
        )
    }

    fun getDataOptions(): String = sheetNames.dataOptions()

    fun getDefaultProductVariations(): List<String> {
        return productVariationHelper.getDefaultProductVariations().entries.map { it.name!! }
    }

    fun getSize(): String = productVariationHelper.getSizeDefaultProductVariation().name!!

    private fun getColor(): String = productVariationHelper.getColorDefaultProductVariation().name!!

    fun getPrepack(): String = getProductVariationOptionNames().bulkUploaderPrepackOptionName

    fun getMultipleSize(): String = getProductVariationOptionNames().bulkUploaderMultipleSizeOptionName

    fun getMultipleColor(): String {
        return getColor() + SEPARATOR +
            stringTranslator.get("xlsx_bulk_uploader.data_options.multiple")
    }

    fun getMaxRetailPrice(currencyUnit: CurrencyUnit): String {
        val brandToken = currentUserEntityProvider.getIfInScope()?.getBrandTokenOrNull()
        val maxRetailPrice = productOptionPriceConstraints.getMaxRetailPrice(brandToken, currencyUnit)
        return formatMaxRetailPrice(maxRetailPrice, currencyUnit)
    }

    fun formatMaxRetailPrice(maxRetailPrice: FaireMoney, currencyUnit: CurrencyUnit): String =
        getCurrencyString(maxRetailPrice.amountCents!!, currencyUnit)

    fun getSampleWeightOrDimensionsNumber(): String {
        return getDecimalString(4_25)
    }

    fun getRetailPriceMinMultipleOfWholesale(brandToken: Token<BRAND>): String {
        val minRetailPriceToWholesalePriceRatio = settings.get(
            brandToken,
            ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        )
        return getDecimalString((1_00 * minRetailPriceToWholesalePriceRatio).toLong())
    }

    fun getRetailPriceMaxMultipleOfWholesale(brandToken: Token<BRAND>): String {
        val maxRetailPriceToWholesalePriceRatio = settings.get(
            brandToken,
            ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        )
        return getDecimalString((1_00 * maxRetailPriceToWholesalePriceRatio).toLong())
    }

    fun getWholeSalePriceGreaterThan(currencyUnit: CurrencyUnit): String {
        return getCurrencyString(0, currencyUnit)
    }

    fun getDefaultCustomizationCharge(currencyUnit: CurrencyUnit): String {
        return getCurrencyString(0, currencyUnit, MoneyFormatter.ShowCents.ALWAYS)
    }

    private fun getCurrencySymbol(currencyUnit: CurrencyUnit): String {
        // We can't just use currencyUnit.getSymbol() as in some locales it adds "US$" or "CAD" which is not compatible with
        // excel sheets.
        return when (currencyUnit) {
            CurrencyUnit.CAD -> "$"
            CurrencyUnit.USD -> "$"
            CurrencyUnit.GBP -> "£"
            CurrencyUnit.EUR -> "€"
            CurrencyUnit.AUD -> "$"
            CurrencyUnitConstants.MXN -> "MX$"
            else -> ""
        }
    }

    private fun getCurrencyString(
        amountCents: Long,
        currencyUnit: CurrencyUnit,
        showCents: MoneyFormatter.ShowCents = MoneyFormatter.ShowCents.NONZERO,
    ): String {
        // We initially just let FaireMoney format but the prefix/suffix dollar amounts and grouping characters would be
        // incompatible with what brands would enter in the spreadsheet.  Instead, just use FaireMoney for decimal
        // formatting and prefix the expected currency character as expected by the spreadsheets.
        val currencyStringBuilder = StringBuilder()
        return currencyStringBuilder.append(getCurrencySymbol(currencyUnit))
            .append(getDecimalString(amountCents, showCents))
            .toString()
    }

    private fun getDecimalString(
        amountWith2DecimalPoints: Long,
        showCents: MoneyFormatter.ShowCents = MoneyFormatter.ShowCents.NONZERO,
    ): String {
        // Not a dollar amount but currency code is mandatory so set to USD
        return moneyFormatter.format(
            moneyOf(amountWith2DecimalPoints, CurrencyUnit.USD),
            showCurrencySymbol = false,
            showCents = showCents,
        )
    }

    private fun getProductVariationOptionNames(): ProductVariationOptionNames {
        return productVariationOptionNamesProvider.get()
    }
}
