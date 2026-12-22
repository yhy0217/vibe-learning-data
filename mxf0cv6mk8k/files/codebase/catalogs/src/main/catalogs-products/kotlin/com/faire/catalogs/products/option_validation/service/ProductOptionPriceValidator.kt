package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.service.BrandProductPriceValidator
import com.faire.catalogs.products.service.ProductValidator.ValidationFor.POST_UPDATE
import com.faire.catalogs.products.service.ProductValidator.ValidationFor.PRE_CREATE
import com.faire.catalogs.products.service.ValidatePriceContents.No
import com.faire.catalogs.products.service.ValidatePriceContents.Yes
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.Product.MerchandisingType.MERCHANDISING_TYPE_UNKNOWN
import com.faire.proto.data.Product.MerchandisingType.REGULAR
import com.faire.proto.data.Product.State.DELETED
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates product option prices.
 */
@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductOptionPriceValidator @Inject internal constructor(
    private val brandProductPriceValidator: BrandProductPriceValidator,
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val product = validationContext.productUpdateDetails
        val productOptionUpdateMask = validationContext.productOptionUpdateMask
        val validationFor = validationContext.validationFor

        val validatedPrices = when (product.merchandisingType) {
            // Custom products are created in the Brand Invoicing tool which is only launched for
            // countries with USD shop currency. Therefore, we don't need to provide specific
            // currency or validation flags
            CUSTOM -> brandProductPriceValidator.validateCustomProductOptionPrice(
                productOption,
                productOptionUpdateMask,
            )

            // Always validate structure if we're validating contents
            MERCHANDISING_TYPE_UNKNOWN,
            REGULAR,
            DISPLAY,
            null,
            -> {
                val shouldValidatePriceContents = product.lifecycleState != DRAFT
                    && product.state != DELETED
                    && product.lifecycleState != SOFT_DELETED
                    && (validationFor == PRE_CREATE || validationFor == POST_UPDATE)
                brandProductPriceValidator.validateProductOptionPrices(
                    productOption = productOption,
                    validatePriceContents = if (shouldValidatePriceContents) Yes(product.brandToken) else No,
                    updateMask = productOptionUpdateMask,
                )
            }
        }
        validatedProductOptionDataBuilder.prices(validatedPrices)
    }
}
