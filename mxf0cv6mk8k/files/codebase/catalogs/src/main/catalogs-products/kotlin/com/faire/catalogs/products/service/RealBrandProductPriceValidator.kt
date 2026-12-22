package com.faire.catalogs.products.service

import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.address.toPriceGeoConstraint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.catalogs.products.validation.service.ProductPriceGeoConstraintValidator
import com.faire.catalogs.products.validation.service.RequiredCustomizationChargeValidator
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.money.compareTo
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductOptionPriceConstraints
import com.faire.product.ProductPriceRatioValidator
import com.faire.product.ProductPriceSettings
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_CURRENCY_FOR_CUSTOMIZATION_CHARGE
import com.faire.product.exceptions.ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_IS_NON_POSITIVE
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.product.exceptions.ProductValidationException.Type.WHOLESALE_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.service.LocalizedMessage
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.money.IllegalCurrencyException

@Singleton
internal class RealBrandProductPriceValidator @Inject constructor(
    private val productOptionPriceConstraints: ProductOptionPriceConstraints,
    private val geoSpecificPricing: GeoSpecificPricing,
    private val geoConstraintValidator: ProductPriceGeoConstraintValidator,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val settings: Settings,
    private val brandCatalogCurrencyProvider: BrandCatalogCurrencyProvider,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val currentUserEntityProvider: ActionScopedOptional<CurrentUserEntity>,
) : BrandProductPriceValidator {
    /**
     * Custom products are created in Brand Invoicing tool to create customizable line items.
     * They need very little validation.
     */
    override fun validateCustomProductOptionPrice(
        productOption: BrandProductOptionUpdate,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
        // if we're not updating the lifecycleState and the prices, we don't need to return them here since they'll be
        // ignored downstream anyways.
        if (!(
                updateMask.contains(BrandProductOptionUpdate::lifecycleState) &&
                    updateMask.contains(BrandProductOptionUpdate::prices)
                )
        ) {
            return mapOf()
        }
        if (productOption.lifecycleState == Product.LifecycleState.SOFT_DELETED) return mapOf()
        // Custom products should not validate contents, because brands often use them to manually correct issues.
        return validatePrices(
            prices = productOption.prices,
            validatePriceContents = ValidatePriceContents.No,
        )
    }

    override fun validateProductOptionPrices(
        productOption: BrandProductOptionUpdate,
        validatePriceContents: ValidatePriceContents,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
        if (!(
                updateMask.contains(BrandProductOptionUpdate::lifecycleState) &&
                    updateMask.contains(BrandProductOptionUpdate::prices)
                )
        ) {
            return mapOf()
        }
        if (productOption.lifecycleState == Product.LifecycleState.SOFT_DELETED) return mapOf()
        for (price in productOption.prices) {
            validatePrice(price, validatePriceContents)
        }

        val validatedPrices = validatePrices(productOption.prices, validatePriceContents)

        // Currency validation is separated here because custom products have different requirements.
        when (validatePriceContents) {
            is ValidatePriceContents.Yes -> validateBrandCurrency(
                prices = validatedPrices,
                brandCurrency = brandCatalogCurrencyProvider.get(validatePriceContents.brandToken),
            )
            ValidatePriceContents.No -> Unit
        }

        return validatedPrices
    }

    override fun validateCustomizationCharges(customization: ProductCustomization) {
        val charges = customization.additionalCharges

        if (charges.isEmpty()) {
            throw ProductValidationException(
                fieldName = "customizations.additionalCharges",
                type = CUSTOMIZATION_CHARGE_IS_MISSING,
                debugMessage = stringTranslator.get(LocaleKey.ENGLISH, CUSTOMIZATION_CHARGE_IS_MISSING.localizationKey),
            )
        }

        val validatedCurrencies = mutableSetOf<String>()

        for (charge in charges) {
            validateCustomizationCharge(charge)

            val currency = charge.additionalCharge!!.currency!!
            if (currency in validatedCurrencies) {
                throw ProductValidationException(
                    type = DUPLICATE_CURRENCY_FOR_CUSTOMIZATION_CHARGE,
                    localizedMessage = LocalizedMessage(
                        localizationKey = "product.validation.duplicate_currency_for_customization_charge",
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        "product.validation.duplicate_currency_for_customization_charge",
                    ),
                )
            }

            validatedCurrencies.add(currency)
        }

        if (RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)) {
            throw ProductValidationException(
                fieldName = "customizations.additionalCharges",
                type = CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
                debugMessage = stringTranslator.get(
                    localeKey = LocaleKey.ENGLISH,
                    key = CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION.localizationKey,
                ),
            )
        }
    }

    private fun validateCustomizationCharge(charge: ProductCustomizationAdditionalCharge) {
        val geoConstraint = charge.geoConstraint?.toPriceGeoConstraint()
            ?: throw badRequest("geoConstraint cannot be null")
        geoConstraintValidator.validateSupportedGeoConstraint(geoConstraint)

        val price = charge.additionalCharge ?: throw badRequest("additionalCharge cannot be null")
        if (price.amountCents == null) {
            throw badRequest("additionalCharge.amountCents cannot be null")
        }

        val currencyString = price.currency ?: throw badRequest("additionalCharge.currency cannot be null")
        val currency = try {
            CurrencyUnit.of(currencyString)
        } catch (e: IllegalCurrencyException) {
            throw badRequest("invalid currency ${price.currency}")
        }

        geoConstraintValidator.validateSupportedCurrency(currency, geoConstraint)
    }

    override fun validatePrices(
        prices: List<Price>,
        validatePriceContents: ValidatePriceContents,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
        return prices.map { validatePrice(it, validatePriceContents) }
            .associateBy { it.priceGeoConstraint }
    }

    /**
     * Validates the structure of the price, and that prices are within our min/max price bounds
     * If [validateContents] is true, it also validates that this is a supported GeoConstraint for this [brandToken]
     */
    override fun validatePrice(
        price: Price,
        validatePriceContents: ValidatePriceContents,
    ): ValidatedOptionPrice {
        return when (val structuredPrice = validateStructure(price)) {
            is ValidatedOptionPrice.Delete -> structuredPrice
            is ValidatedOptionPrice.Update -> {
                geoConstraintValidator.validateSupportedGeoConstraint(structuredPrice.priceGeoConstraint)
                geoConstraintValidator.validateSupportedCurrency(
                    structuredPrice.currency,
                    structuredPrice.priceGeoConstraint,
                )
                when (validatePriceContents) {
                    is ValidatePriceContents.Yes -> validateContentWithContext(
                        structuredPrice,
                        validatePriceContents.brandToken,
                    )
                    ValidatePriceContents.No -> Unit
                }
                structuredPrice
            }
        }
    }

    private fun validateBrandCurrency(
        prices: Map<PriceGeoConstraint, ValidatedOptionPrice>,
        brandCurrency: CurrencyUnit,
    ) {
        val geoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(brandCurrency)

        if (!prices.containsKey(geoConstraint) && !prices.containsKey(USA_PRICE_GEOCONSTRAINT)) {
            throw ProductValidationException(
                type = NO_OPTION_PRICING_IN_CURRENCY_OR_USD,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product_option.validation.missing_price_in_currency",
                    brandCurrency.code,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product_option.validation.missing_price_in_currency",
                    brandCurrency.code,
                ),
            )
        }
    }

    private fun validateStructure(price: Price): ValidatedOptionPrice {
        val wholesalePrice = price.wholesalePrice
        val retailPrice = price.retailPrice

        val geoConstraint = price.getPriceGeoConstraint()
        // Check we have all or nothing prices
        if ((wholesalePrice != null) != (retailPrice != null)) {
            throw badRequest("must specify wholesalePrice and retailPrice together")
        }

        if (wholesalePrice == null && retailPrice == null) {
            // This is a hack that allows client to indicate price deletion through PATCH.
            return ValidatedOptionPrice.Delete(geoConstraint)
        }

        when {
            wholesalePrice!!.amountCents == null -> throw badRequest(
                "positive ${price.wholesalePrice!!.currency} wholesale price is required",
            )
            retailPrice!!.amountCents == null -> throw badRequest(
                "positive ${price.retailPrice!!.currency} retail price is required",
            )
            wholesalePrice.currency == null -> throw badRequest("invalid currency 'null'")
            wholesalePrice.currency != retailPrice.currency -> throw badRequest(
                "currency for prices do not match: " +
                    "wholesalePrice is ${wholesalePrice.currency} but retailPrice is ${retailPrice.currency}",
            )
            wholesalePrice.amountCents!! < 0 -> throw ProductValidationException(
                type = WHOLESALE_PRICE_IS_NON_POSITIVE,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.wholesale_price_is_non_positive",
                    wholesalePrice.currency!!,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.wholesale_price_is_non_positive",
                    wholesalePrice.currency!!,
                ),
            )
            retailPrice.amountCents!! < 0 -> throw ProductValidationException(
                type = RETAIL_PRICE_IS_NON_POSITIVE,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.retail_price_is_non_positive",
                    retailPrice.currency!!,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.retail_price_is_non_positive",
                    retailPrice.currency!!,
                ),
            )
            else -> Unit
        }

        val currency = try {
            CurrencyUnit.of(wholesalePrice.currency)
        } catch (e: IllegalCurrencyException) {
            throw badRequest("invalid currency ${wholesalePrice.currency}")
        }

        return ValidatedOptionPrice.Update(
            priceGeoConstraint = geoConstraint,
            wholesalePriceMinor = wholesalePrice.amountCents!!.toULong(),
            retailPriceMinor = retailPrice.amountCents!!.toULong(),
            currency = currency,
        )
    }

    private fun validateContentWithContext(
        price: ValidatedOptionPrice.Update,
        brandToken: Token<BRAND>,
    ) {
        validateMinPrice(price)
        validateMaxRetailPrice(price, brandToken)
        validatePriceRatio(price, brandToken)
    }

    private fun validateMaxRetailPrice(price: ValidatedOptionPrice.Update, brandToken: Token<BRAND>) {
        val geoConstraint = price.priceGeoConstraint
        val maxRetailPrice = getMaxRetailPrices(geoConstraint)
        if (price.retailPrice() > maxRetailPrice) {
            val formattedMoney = formatMoneyForError(maxRetailPrice, brandToken)
            throw ProductValidationException(
                type = RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.retail_price_exceeds_maximum_price",
                    formattedMoney,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.retail_price_exceeds_maximum_price",
                    formattedMoney,
                ),
            )
        }
    }

    private fun getMaxRetailPrices(priceGeoConstraint: PriceGeoConstraint): FaireMoney {
        val currency = geoSpecificPricing.getCurrencyForPriceGeoConstraint(priceGeoConstraint) ?: USD
        val brandToken = currentUserEntityProvider.getIfInScope()?.getBrandTokenOrNull()
        return productOptionPriceConstraints.getMaxRetailPrice(brandToken, currency)
    }

    private fun validatePriceRatio(
        price: ValidatedOptionPrice.Update,
        brandToken: Token<BRAND>,
    ) {
        val minimumRetailToWholesalePriceRatio = settings.get(
            brandToken,
            ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        )
        val maximumRetailToWholesalePriceRatio = settings.get(
            brandToken,
            ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO,
        )
        if (!ProductPriceRatioValidator.isRetailToWholesaleRatioValid(
                retailPriceMinor = price.retailPrice().amountCents!!,
                wholesalePriceMinor = price.wholesalePrice().amountCents!!,
                minimumRatio = minimumRetailToWholesalePriceRatio,
                maximumRatio = maximumRetailToWholesalePriceRatio,
            )
        ) {
            val formattedRetailPrice = formatMoneyForError(price.retailPrice(), brandToken)
            val formattedWholesalePrice = formatMoneyForError(price.wholesalePrice(), brandToken)

            throw ProductValidationException(
                type = RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.retail_price_needs_to_be_between_wholesale_multiple",
                    formattedRetailPrice,
                    minimumRetailToWholesalePriceRatio,
                    maximumRetailToWholesalePriceRatio,
                    formattedWholesalePrice,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.retail_price_needs_to_be_between_wholesale_multiple",
                    formattedRetailPrice,
                    minimumRetailToWholesalePriceRatio,
                    maximumRetailToWholesalePriceRatio,
                    formattedWholesalePrice,
                ),
            )
        }
    }

    /**
     * Formats [money] for a brand-facing validation error using the brand's catalog locale rather than the caller's
     * session locale, so the copy is correct even when a non-brand principal (e.g. Customer Support) edits the product.
     */
    private fun formatMoneyForError(money: FaireMoney, brandToken: Token<BRAND>): String {
        val brandCurrencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(
            brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken),
        )
        return moneyFormatter.formatWithLocale(
            currencyLocaleKey = brandCurrencyLocaleKey,
            money = money,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
    }

    private fun validateMinPrice(price: ValidatedOptionPrice.Update) {
        if (price.wholesalePriceMinor <= 0u) {
            val wholesalePriceCurrency = price.currency
            throw ProductValidationException(
                type = WHOLESALE_PRICE_IS_NON_POSITIVE,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.wholesale_price_is_non_positive",
                    wholesalePriceCurrency,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.wholesale_price_is_non_positive",
                    wholesalePriceCurrency,
                ),
            )
        }
        if (price.retailPriceMinor <= 0u) {
            val retailPriceCurrency = price.currency
            throw ProductValidationException(
                type = RETAIL_PRICE_IS_NON_POSITIVE,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.retail_price_is_non_positive",
                    retailPriceCurrency,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.retail_price_is_non_positive",
                    retailPriceCurrency,
                ),
            )
        }
    }
}

internal sealed interface ValidatePriceContents {
    object No : ValidatePriceContents
    data class Yes(val brandToken: Token<BRAND>) : ValidatePriceContents
}
