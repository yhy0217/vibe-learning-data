package com.faire.shop_integration.converters

import com.faire.api.ApiException
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.equalsDelta
import com.faire.common.toCurrencyUnit
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.product.ProductPriceSettings
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.PRICE_SYNC_MARGIN_COMPARISON_TOLERANCE
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES
import com.faire.shop_integration.converters.ShopifyToFaireProductPriceConverter.Percentages
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionPrice
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting.Companion.DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationAndShopManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.math.RoundingMode.HALF_EVEN
import kotlin.collections.getOrElse
import kotlin.math.ceil

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

@Singleton
internal class ShopifyToFaireProductPriceConverter @Inject internal constructor(
    private val shopifyLocationAndShopManager: ShopifyLocationAndShopManager,
    private val brandLinkScoping: BrandLinkScoping,
    private val settings: Settings,
) {
    private val marginComparisonTolerance: BigDecimal
        get() = settings.get(PRICE_SYNC_MARGIN_COMPARISON_TOLERANCE)

    private val supportedShopCurrencies: Set<CurrencyUnit>
        get() = settings.get(SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES)

    fun toFairePriceUpdate(
        session: ReadSession,
        currencyToPercentages: Map<CurrencyUnit, Percentages>,
        dbPosProductOption: DbPosProductOption,
        caseSizeDivisor: Long,
    ): InternalProductOptionPricesUpdate {
        return InternalProductOptionPricesUpdate(
            convertPricesWithShopCurrenciesCoverageCheck(
                session = session,
                currencyToPercentages = currencyToPercentages,
                dbPosProductOption = dbPosProductOption,
                caseSizeDivisor = caseSizeDivisor,
            ),
        )
    }

    fun toFairePriceUpdateSotOnly(
        session: ReadSession,
        currencyToPercentages: Map<CurrencyUnit, Percentages>,
        dbPosProductOption: DbPosProductOption,
        dbFaireBrandProductOptionPrices: List<DbFaireBrandProductOptionPrice>,
        priceConversionSetting: PriceConversionSetting,
        caseSizeDivisor: Long,
    ): InternalProductOptionPricesUpdate {
        val computedPrices = convertPricesWithShopCurrenciesCoverageCheck(
            session = session,
            currencyToPercentages = currencyToPercentages,
            dbPosProductOption = dbPosProductOption,
            caseSizeDivisor = caseSizeDivisor,
        )

        val sotOnlyPrices = computedPrices.mapNotNull { price ->
            val currencyCode = price.retailPrice?.currency ?: price.wholesalePrice?.currency
            val hasExistingFairePrice = currencyCode != null &&
                dbFaireBrandProductOptionPrices.any { it.currency?.code == currencyCode && !it.deleted }
            if (!hasExistingFairePrice) return@mapNotNull null

            preserveNonSotPrice(
                session = session,
                computedPrice = price,
                dbFaireBrandProductOptionPrices = dbFaireBrandProductOptionPrices,
                priceConversionSetting = priceConversionSetting,
            )
        }

        return InternalProductOptionPricesUpdate(sotOnlyPrices)
    }

    private fun preserveNonSotPrice(
        session: ReadSession,
        computedPrice: InternalProductOption.Price,
        dbFaireBrandProductOptionPrices: List<DbFaireBrandProductOptionPrice>,
        priceConversionSetting: PriceConversionSetting,
    ): InternalProductOption.Price {
        val currencyCode = computedPrice.retailPrice?.currency ?: computedPrice.wholesalePrice?.currency
        val dbExistingFairePrice = currencyCode?.let { code ->
            dbFaireBrandProductOptionPrices.firstOrNull { it.currency?.code == code && !it.deleted }
        }
        val minRatio = settings.get(brandLinkScoping.faireBrandToken, ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO)
        val maxRatio = settings.get(brandLinkScoping.faireBrandToken, ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO)

        return ShopifyNonSourceOfTruthPriceUtils.getNonSotPriceOrFallback(
            session = session,
            dbExistingFairePrice = dbExistingFairePrice,
            computedPrice = computedPrice,
            currencyCode = currencyCode,
            priceConversionSetting = priceConversionSetting,
            minRatio = minRatio,
            maxRatio = maxRatio,
        )
    }

    fun convertPricesWithShopCurrenciesCoverageCheck(
        session: ReadSession,
        currencyToPercentages: Map<CurrencyUnit, Percentages>,
        dbPosProductOption: DbPosProductOption,
        caseSizeDivisor: Long,
    ): List<InternalProductOption.Price> {
        check(currencyToPercentages.keys.containsAll(supportedShopCurrencies)) {
            "Currency to percentages map must contain all supported shop currencies"
        }

        return convertPrices(
            session = session,
            currencyToPercentages = currencyToPercentages,
            dbPosProductOption = dbPosProductOption,
            caseSizeDivisor = caseSizeDivisor,
        )
    }

    fun convertPrices(
        session: ReadSession,
        currencyToPercentages: Map<CurrencyUnit, Percentages>,
        dbPosProductOption: DbPosProductOption,
        caseSizeDivisor: Long,
    ): List<InternalProductOption.Price> {
        val productOptionPrices = dbPosProductOption.prices
            .filter { dbPrice ->
                val faireCurrencyUnit = try {
                    dbPrice.currency_code.toCurrencyUnit()?.toFaireCurrencyUnit()
                } catch (e: IllegalArgumentException) {
                    null
                }
                faireCurrencyUnit in supportedShopCurrencies && faireCurrencyUnit in currencyToPercentages
            }
            .mapNotNull { dbPosProductOptionPrice ->
                val currency = dbPosProductOptionPrice.currency_code
                val percentages = currencyToPercentages.getPercentagesByCurrency(
                    currency = currency.toCurrencyUnit()!!.toFaireCurrencyUnit(),
                    dbPosProductOptionId = dbPosProductOption.id,
                    dbPosProductOptionPriceId = dbPosProductOptionPrice.id,
                ) ?: return@mapNotNull null

                val retailPrice = convertRetailPrice(
                    priceCents = dbPosProductOptionPrice.price_minor,
                    retailPricePercentage = percentages.retailPricePercentage,
                    currency = dbPosProductOptionPrice.currency_code,
                    caseSizeDivisor = caseSizeDivisor,
                )

                val wholesalePrice = convertWholesalePrice(
                    priceCents = dbPosProductOptionPrice.price_minor,
                    wholesalePricePercentage = percentages.wholesalePricePercentage,
                    currency = dbPosProductOptionPrice.currency_code,
                    caseSizeDivisor = caseSizeDivisor,
                )

                if (retailPrice == null || wholesalePrice == null) {
                    null
                } else {
                    InternalProductOption.Price(retailPrice = retailPrice, wholesalePrice = wholesalePrice)
                }
            }

        return productOptionPrices.ifEmpty {
            // Backwards compatibility if new table not used

            val usdPercentages = currencyToPercentages.getPercentagesByCurrency(
                currency = USD,
                dbPosProductOptionId = dbPosProductOption.id,
                dbPosProductOptionPriceId = null,
            ) ?: return listOf()

            getProductOptionPricesFromDeprecatedFields(
                session = session,
                usdRetailPricePercentage = usdPercentages.retailPricePercentage,
                usdWholesalePricePercentage = usdPercentages.wholesalePricePercentage,
                dbPosProductOption = dbPosProductOption,
                caseSizeDivisor = caseSizeDivisor,
            )
        }
    }

    /**
     * Calculate price conversion percentages for all supported shop currencies.
     * This method handles margin preservation logic and margin transition scenarios.
     */
    fun getCurrencyToPercentagesMap(
        session: ReadSession,
        faireBrandToken: Token<BRAND>,
        dbFaireBrandProductOptionPrices: List<DbFaireBrandProductOptionPrice>,
        priceConversionSetting: PriceConversionSetting,
        preserveMarginOnFaire: Boolean,
        marginToPreserveOnFaire: PriceConversionSetting? = null,
    ): Map<CurrencyUnit, Percentages> {
        if (!preserveMarginOnFaire) {
            return supportedShopCurrencies.associateWith {
                Percentages(
                    retailPricePercentage = priceConversionSetting.retailPricePercentage.toBigDecimalWithScale(),
                    wholesalePricePercentage = priceConversionSetting.wholesalePricePercentage.toBigDecimalWithScale(),
                )
            }
        }

        return supportedShopCurrencies.associateWith { currency ->
            getPercentagesForCurrency(
                session = session,
                faireBrandToken = faireBrandToken,
                currency = currency,
                dbFaireBrandProductOptionPrices = dbFaireBrandProductOptionPrices,
                priceConversionSetting = priceConversionSetting,
                preserveMarginOnFaire = preserveMarginOnFaire,
                marginToPreserveOnFaire = marginToPreserveOnFaire,
            )
        }
    }

    /**
     * Calculate price conversion percentages for a single currency.
     * This handles margin preservation, margin comparison tolerance, and margin transition scenarios.
     *
     * When [preserveMarginOnFaire] is true, this method calculates percentages based on the existing
     * Faire product option prices to preserve the margin. If the existing margin is within tolerance
     * of the default margin (or [marginToPreserveOnFaire] if provided), it uses the default margin.
     */
    fun getPercentagesForCurrency(
        session: ReadSession,
        faireBrandToken: Token<BRAND>,
        currency: CurrencyUnit,
        dbFaireBrandProductOptionPrices: List<DbFaireBrandProductOptionPrice>,
        priceConversionSetting: PriceConversionSetting,
        preserveMarginOnFaire: Boolean,
        marginToPreserveOnFaire: PriceConversionSetting? = null,
    ): Percentages {
        val defaultPercentages = Percentages(
            retailPricePercentage = priceConversionSetting.retailPricePercentage.toBigDecimalWithScale(),
            wholesalePricePercentage = priceConversionSetting.wholesalePricePercentage.toBigDecimalWithScale(),
        )

        if (!preserveMarginOnFaire) {
            return defaultPercentages
        }

        val dbFaireBrandProductOptionPrice = getFaireProductOptionPriceByCurrencyOrNull(
            session = session,
            dbFaireBrandProductOptionPrices = dbFaireBrandProductOptionPrices,
            currency = currency,
        ) ?: return defaultPercentages

        val percentagesFromPrices = calculatePricePercentagesBasedOnPreservedMarginOrFallbackToDefault(
            session = session,
            dbFaireBrandProductOptionPrice = dbFaireBrandProductOptionPrice,
            priceConversionSetting = priceConversionSetting,
        )

        // By treating "close enough" margins as equivalent, this logic allows prices to be "adjusted back" to the
        // intended standard margin, preventing the perpetuation of small differences and long-term divergence.
        if (percentagesFromPrices.isEquivalentTo(defaultPercentages, marginComparisonTolerance)) {
            return defaultPercentages
        }

        val percentagesFromMarginToPreserve = marginToPreserveOnFaire?.toPercentages()

        val logMetadata = mapOf(
            "dbFaireBrandProductOption" to dbFaireBrandProductOptionPrice.productOptionToken,
            "dbFaireBrandProductOptionPrice" to dbFaireBrandProductOptionPrice.id,
            "currency" to currency,
            "defaultPercentages" to defaultPercentages,
            "percentagesFromPrices" to percentagesFromPrices,
            "percentagesFromMarginToPreserve" to (percentagesFromMarginToPreserve ?: "null"),
        )

        // If a brand is changing the default margin in Shopify and requests us to update non-sot prices, we need to
        // identify if the current price has the old default margin, if it does then we update to the new default margin,
        // otherwise we keep the current margin.
        //
        // For example, if the default margin in Shopify is 50% and the brand changes it to 60%, and the current price in
        // Faire has a margin of 50%, then we update it to 60%. If the current price in Faire has a margin of 55%,
        // then we keep 55%.
        val useDefaultMargin = percentagesFromMarginToPreserve != null &&
            percentagesFromPrices.isEquivalentTo(percentagesFromMarginToPreserve, marginComparisonTolerance)

        return if (useDefaultMargin) {
            logger.filteredInfo(faireBrandToken, logMetadata) { "Using default margin for product option price" }
            defaultPercentages
        } else {
            logger.filteredInfo(faireBrandToken, logMetadata) { "Using margin from prices for product option price" }
            percentagesFromPrices
        }
    }

    private fun getProductOptionPricesFromDeprecatedFields(
        session: ReadSession,
        usdRetailPricePercentage: BigDecimal,
        usdWholesalePricePercentage: BigDecimal,
        dbPosProductOption: DbPosProductOption,
        caseSizeDivisor: Long,
    ): List<InternalProductOption.Price> {
        val currency = try {
            shopifyLocationAndShopManager.getShopDefaultCurrencyOrThrow(session, dbPosProductOption.pos_link_id)
        } catch (e: IllegalStateException) {
            throw ApiException.serverError("Shop currency is unavailable")
        }
        return if (currency == "USD" && dbPosProductOption.price_amount != null) {
            val retailPrice = convertRetailPrice(
                priceCents = dbPosProductOption.price_amount!!,
                retailPricePercentage = usdRetailPricePercentage,
                currency = currency,
                caseSizeDivisor = caseSizeDivisor,
            )
            val wholesalePrice = convertWholesalePrice(
                priceCents = dbPosProductOption.price_amount!!,
                wholesalePricePercentage = usdWholesalePricePercentage,
                currency = currency,
                caseSizeDivisor = caseSizeDivisor,
            )
            if (retailPrice == null || wholesalePrice == null) {
                listOf()
            } else {
                listOf(InternalProductOption.Price(retailPrice = retailPrice, wholesalePrice = wholesalePrice))
            }
        } else {
            listOf()
        }
    }

    private fun convertRetailPrice(
        priceCents: Long,
        retailPricePercentage: BigDecimal,
        currency: String,
        caseSizeDivisor: Long,
    ): FaireMoney? {
        return convertPrice(
            priceCents = priceCents,
            percentage = retailPricePercentage,
            currency = currency,
            shouldRoundUp = shouldRoundUpRetailPrice(retailPricePercentage),
            caseSizeDivisor = caseSizeDivisor,
        )
    }

    private fun convertWholesalePrice(
        priceCents: Long,
        wholesalePricePercentage: BigDecimal,
        currency: String,
        caseSizeDivisor: Long,
    ): FaireMoney? {
        return convertPrice(
            priceCents = priceCents,
            percentage = wholesalePricePercentage,
            currency = currency,
            shouldRoundUp = shouldRoundUpWholesalePrice(wholesalePricePercentage),
            caseSizeDivisor = caseSizeDivisor,
        )
    }

    private fun convertPrice(
        priceCents: Long,
        percentage: BigDecimal,
        currency: String,
        shouldRoundUp: Boolean,
        caseSizeDivisor: Long,
    ): FaireMoney? {
        val convertedPriceWithoutRounding = (priceCents.toDouble() * percentage.toDouble() / 100.0)

        // To be sure that we will create a product within the valid price range, we need to round up the price in some
        // cases. For more details see https://github.com/Faire/backend/pull/140304
        val convertedPrice = if (shouldRoundUp) ceil(convertedPriceWithoutRounding) else convertedPriceWithoutRounding

        val convertedPriceCents = convertedPrice.toLong()

        val normalizedPriceCents = if (caseSizeDivisor > 1) {
            ceil(convertedPriceCents.toDouble() / caseSizeDivisor).toLong()
        } else {
            convertedPriceCents
        }

        return if (normalizedPriceCents <= 0L) {
            null
        } else {
            moneyOf(normalizedPriceCents, currency)
        }
    }

    private fun shouldRoundUpRetailPrice(percentage: BigDecimal): Boolean {
        if (percentage == 100L.toBigDecimalWithScale()) {
            return false
        }
        val minimumRetailToWholesalePricePercentage = settings.get(
            brandLinkScoping.faireBrandToken,
            ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        ) * 100
        return percentage <= minimumRetailToWholesalePricePercentage.toBigDecimalWithScale()
    }

    private fun shouldRoundUpWholesalePrice(percentage: BigDecimal): Boolean {
        if (percentage == 100L.toBigDecimalWithScale()) {
            return false
        }
        val maximumWholesaleToRetailPricePercentage = 100 / settings.get(
            brandLinkScoping.faireBrandToken,
            ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        )
        return percentage <= maximumWholesaleToRetailPricePercentage.toBigDecimalWithScale()
    }

    private fun getFaireProductOptionPriceByCurrencyOrNull(
        session: ReadSession,
        dbFaireBrandProductOptionPrices: List<DbFaireBrandProductOptionPrice>,
        currency: CurrencyUnit,
    ): DbFaireBrandProductOptionPrice? {
        return dbFaireBrandProductOptionPrices.firstOrNull { dbPrice ->
            dbPrice.currency == currency.toJodaCurrencyUnit()
        }
    }

    // Calculate the price percentages based on the preserved margin if both wholesale and retail prices
    // for the product option price on Faire exist.
    // Otherwise, fallback to the price percentages in price conversion setting.
    private fun calculatePricePercentagesBasedOnPreservedMarginOrFallbackToDefault(
        session: ReadSession,
        dbFaireBrandProductOptionPrice: DbFaireBrandProductOptionPrice,
        priceConversionSetting: PriceConversionSetting,
    ): Percentages {
        val wholesalePriceCents = dbFaireBrandProductOptionPrice.wholesalePriceCents
        val retailPriceCents = dbFaireBrandProductOptionPrice.retailPriceCents

        if (wholesalePriceCents == null || retailPriceCents == null || wholesalePriceCents == 0L || retailPriceCents == 0L) {
            return Percentages(
                retailPricePercentage = priceConversionSetting.retailPricePercentage.toBigDecimalWithScale(),
                wholesalePricePercentage = priceConversionSetting.wholesalePricePercentage.toBigDecimalWithScale(),
            )
        }

        return when {
            priceConversionSetting.isRetailPriceSourceOfTruth() -> Percentages(
                retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE.toBigDecimalWithScale(),
                wholesalePricePercentage = retailPriceCents.getNonSourceOfTruthPercentage(wholesalePriceCents),
            )

            priceConversionSetting.isWholesalePriceSourceOfTruth() -> Percentages(
                retailPricePercentage = wholesalePriceCents.getNonSourceOfTruthPercentage(retailPriceCents),
                wholesalePricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE.toBigDecimalWithScale(),
            )

            else -> error("One of the price conversion setting percentages must be 100")
        }
    }

    data class Percentages(
        val retailPricePercentage: BigDecimal,
        val wholesalePricePercentage: BigDecimal,
    ) {
        fun isEquivalentTo(other: Percentages, tolerance: BigDecimal): Boolean {
            return retailPricePercentage.equalsDelta(other.retailPricePercentage, tolerance) &&
                wholesalePricePercentage.equalsDelta(other.wholesalePricePercentage, tolerance)
        }
    }
}

private fun Map<CurrencyUnit, Percentages>.getPercentagesByCurrency(
    currency: CurrencyUnit,
    dbPosProductOptionId: Id<DbPosProductOption>,
    dbPosProductOptionPriceId: Id<DbPosProductOptionPrice>?,
): Percentages? {
    return getOrElse(currency) {
        logger.warn(
            message = "Currency to percentages map does not contain key $currency",
            metadata = mapOf(
                "currencyToPercentages" to this,
                "currency" to currency,
                "dbPosProductOptionId" to dbPosProductOptionId,
                "dbPosProductOptionPriceId" to dbPosProductOptionPriceId.toString(),
            ),
        )

        null
    }
}

internal fun Long.toBigDecimalWithScale(): BigDecimal = toBigDecimal().setScale(4, HALF_EVEN)

private fun Double.toBigDecimalWithScale(): BigDecimal = toBigDecimal().setScale(4, HALF_EVEN)

private fun Long.getNonSourceOfTruthPercentage(nonSourceOfTruthPriceCents: Long): BigDecimal {
    val nonSourceOfTruthPrice = nonSourceOfTruthPriceCents.toBigDecimalWithScale()
    val thisPrice = toBigDecimalWithScale()
    val ratio = nonSourceOfTruthPrice / thisPrice
    return DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE.toBigDecimalWithScale() * ratio
}
