package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.nullIfEmpty
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates product option GTIN.
 */
@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductOptionGTINValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val productOptionUpdateMask = validationContext.productOptionUpdateMask
        if (!productOptionUpdateMask.contains(BrandProductOptionUpdate::gtin)) {
            return
        }

        val gtinCode = productOption.gtin?.nullIfEmpty() ?: return
        when (val creationResult = GlobalTradeItemNumber.create(gtinCode)) {
            is GlobalTradeItemNumber -> validatedProductOptionDataBuilder.globalTradeItemNumber(creationResult)
            GlobalTradeItemNumber.ValidationError.INCORRECT_LENGTH -> errorsBuilder.add(
                ProductValidationException(
                    fieldName = "options.gtin",
                    type = ProductValidationException.Type.GTIN_INCORRECT_LENGTH,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        ProductValidationException.Type.GTIN_INCORRECT_LENGTH.localizationKey,
                    ),
                ),
            )
            GlobalTradeItemNumber.ValidationError.NON_NUMERIC -> errorsBuilder.add(
                ProductValidationException(
                    fieldName = "options.gtin",
                    type = ProductValidationException.Type.GTIN_NON_NUMERIC,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        ProductValidationException.Type.GTIN_NON_NUMERIC.localizationKey,
                    ),
                ),
            )
            GlobalTradeItemNumber.ValidationError.INVALID_CHECK_DIGIT -> errorsBuilder.add(
                ProductValidationException(
                    fieldName = "options.gtin",
                    type = ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT.localizationKey,
                    ),
                ),
            )
        }
    }
}
