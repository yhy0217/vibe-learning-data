package com.faire.catalogs.products.validation.service

import com.faire.address.toPriceGeoConstraint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_CURRENCY_FOR_TESTER_PRICE
import com.faire.product.exceptions.ProductValidationException.Type.TESTER_PRICE_AMOUNT_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.TESTER_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.IllegalCurrencyException

@TagProductArea(ProductArea.BRAND_PRICING)
@Singleton
internal class ProductTesterPricesValidator @Inject constructor(
    stringTranslator: StringTranslator,
    private val geoConstraintValidator: ProductPriceGeoConstraintValidator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!validationContext.updateMask.contains(BrandProductUpdate::testerPrices)) return

        validateTesterPrices(validationContext.productUpdate.testerPrices, errorsBuilder)
    }

    private fun validateTesterPrices(
        testerPrices: List<ProductTesterPrice>,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        val validatedCurrencies = mutableSetOf<String>()

        for (testerPrice in testerPrices) {
            validateTesterPrice(testerPrice)

            val currency = testerPrice.testerPrice!!.currency!!
            if (currency in validatedCurrencies) {
                errorsBuilder.add(
                    ProductValidationException(
                        type = DUPLICATE_CURRENCY_FOR_TESTER_PRICE,
                        localizedMessage = LocalizedMessage(
                            localizationKey = "product.validation.duplicate_currency_for_tester_price",
                            currency,
                        ),
                        debugMessage = stringTranslator.get(
                            LocaleKey.ENGLISH,
                            "product.validation.duplicate_currency_for_tester_price",
                            currency,
                        ),
                    ),
                )
            }

            validatedCurrencies.add(currency)
        }
    }

    private fun validateTesterPrice(testerPrice: ProductTesterPrice) {
        val geoConstraint =
            testerPrice.geoConstraint?.toPriceGeoConstraint() ?: throw badRequest("geoConstraint cannot be null")
        geoConstraintValidator.validateSupportedGeoConstraint(geoConstraint)

        val price = testerPrice.testerPrice ?: throw badRequest("testerPrice cannot be null")
        if (price.amountCents == null) {
            throw productValidationException(TESTER_PRICE_AMOUNT_MISSING)
        }
        if (price.amountCents!! < 0) {
            throw productValidationException(TESTER_PRICE_IS_NON_POSITIVE)
        }

        val currencyString = price.currency ?: throw badRequest("testerPrice.currency cannot be null")
        val currency = try {
            CurrencyUnit.of(currencyString)
        } catch (e: IllegalCurrencyException) {
            throw badRequest("invalid currency ${price.currency}")
        }
        geoConstraintValidator.validateSupportedCurrency(currency, geoConstraint)
    }
}
