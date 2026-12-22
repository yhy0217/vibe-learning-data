@file:TagProductArea(ProductArea.FAIRESYNC)

package com.faire.catalogs.products.internal.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.service.ExpectedShipDateStorageValidator
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.common.mapToSet
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.preorder.PreorderConstants
import com.faire.product.GeoSpecificPricing
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.validation.rules.EpochTimestampBounds
import com.faire.validation.rules.EpochTimestampValidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_EXPECTED_SHIP_WINDOW_DAYS = PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER * 366L
private val maxPreorderTimestampMillis = EpochTimestampBounds.maxEpochMillis(ExpectedShipDateStorageValidator.maxBytes)
private val preorderTimestampValidator = EpochTimestampValidator(maxBytes = ExpectedShipDateStorageValidator.maxBytes)

/**
 * Validates internal requests for shop-integration.
 */
@Singleton
internal class CreateInternalProductRequestValidator @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun validateCreateInternalProductRequest(request: InternalCreateProductRequest) {
        if (request.brandToken == null) {
            throw badRequest("brandToken cannot be null")
        }
        val product = request.product ?: throw badRequest("product cannot be null")

        if (product.idempotenceToken.isNullOrBlank()) {
            throw badRequest("Must provide an idempotence token on Products!", "product.idempotenceToken")
        }
        val descriptionLength = product.description?.length ?: 0
        if (descriptionLength > 65536) {
            throw badRequest("Description can not be longer than 65536; Current length = $descriptionLength")
        }
        val variationMap = product.variationMap
        if (variationMap != null) {
            validateCreateInternalProductVariationMap(variationMap)
        }

        for (option in product.options) {
            validateCreateInternalProductOption(option)
        }
    }

    private fun validateCreateInternalProductVariationMap(variationMap: ProductVariationMap) {
        for (entry in variationMap.entries) {
            val entryName = entry.name ?: throw badRequest("Variation map contains an entry without a name")
            if (entryName.length > 180) {
                throw badRequest("Variation name cannot be longer than 180; Found $entryName.")
            }
            if (entry.values.any { it.length > 180 }) {
                throw badRequest(
                    "Variation value can not be longer than 180; Found $entryName with values longer than 180.",
                )
            }
        }
    }

    private fun validateCreateInternalProductOption(option: CreateInternalProductOption) {
        if (option.idempotenceToken.isNullOrBlank()) {
            throw badRequest("Must provide an idempotence token on Options!", "option.idempotenceToken")
        }
        if (option.lifecycleState == Product.LifecycleState.DRAFT) {
            throw badRequest("Options cannot be DRAFT", "option.lifecycleState")
        }
        val globalTradeItemNumber = option.gtin?.let { GlobalTradeItemNumber.create(it) }
        if (globalTradeItemNumber is GlobalTradeItemNumber.ValidationError) {
            throw badRequest("Invalid GTIN: [${option.gtin}] $globalTradeItemNumber", "option.gtin")
        }

        validateCreateInternalProductOptionPrices(option)
        validateCreateInternalProductOptionOrderability(option)
    }

    private fun validateCreateInternalProductOptionOrderability(option: CreateInternalProductOption) {
        if (option.orderabilityType != ProductOption.OrderabilityType.PREORDER) {
            return
        }
        validatePreorderTimestamp(option.expectedShipDate, "option.expectedShipDate")
        validatePreorderTimestamp(option.stopSellingAt, "option.stopSellingAt")
        val expectedShipWindowDays = option.expectedShipWindowDays
        if (expectedShipWindowDays != null && expectedShipWindowDays !in 0..MAX_EXPECTED_SHIP_WINDOW_DAYS) {
            throw badRequest(
                "expectedShipWindowDays must be between 0 and $MAX_EXPECTED_SHIP_WINDOW_DAYS; " +
                    "Found $expectedShipWindowDays.",
                "option.expectedShipWindowDays",
            )
        }
    }

    private fun validatePreorderTimestamp(epochMillis: Long?, fieldName: String) {
        if (preorderTimestampValidator.validate(epochMillis, fieldName) != null) {
            throw badRequest(
                "$fieldName must be between ${EpochTimestampBounds.MIN_EPOCH_MILLIS} and $maxPreorderTimestampMillis; " +
                    "Found $epochMillis.",
                fieldName,
            )
        }
    }

    private fun validateCreateInternalProductOptionPrices(option: CreateInternalProductOption) {
        val supportedProductCurrencies =
            geoSpecificPricing.getSupportedCurrencies().mapToSet { it.toFaireCurrencyUnit() }

        for (price in option.prices) {
            if (price.wholesalePrice == null && price.retailPrice == null) {
                throw badRequest(
                    "InternalProductOption.Price must contain at least one of wholesalePrice or retailPrice",
                )
            }

            validateFaireMoney(
                faireMoney = price.wholesalePrice,
                priceCategory = "wholesalePrice",
                supportedProductCurrencies = supportedProductCurrencies,
            )

            validateFaireMoney(
                faireMoney = price.retailPrice,
                priceCategory = "retailPrice",
                supportedProductCurrencies = supportedProductCurrencies,
            )

            val wholesalePrice = price.wholesalePrice
            val retailPrice = price.retailPrice
            if (wholesalePrice != null && retailPrice != null) {
                if (wholesalePrice.currency != retailPrice.currency) {
                    throw badRequest(
                        "The wholesale price currency must match the retail price currency. " +
                            "Given ${wholesalePrice.currency} and ${retailPrice.currency} respectively.",
                    )
                }
            }
        }
    }

    private fun validateFaireMoney(
        faireMoney: FaireMoney?,
        priceCategory: String,
        supportedProductCurrencies: Set<CurrencyUnit>,
    ) {
        if (faireMoney == null) return
        if (faireMoney.currency == null) {
            throw badRequest(
                "There must be a currency attached to each given price;" +
                    " $priceCategory given without currency.",
                "price.$priceCategory.currency",
            )
        }
        if (org.joda.money.CurrencyUnit.of(faireMoney.currency).toFaireCurrencyUnit() !in supportedProductCurrencies) {
            throw badRequest(
                "Only $supportedProductCurrencies prices are supported;" +
                    " ${faireMoney.currency} given as $priceCategory.",
                "price.$priceCategory.currency",
            )
        }
    }
}
