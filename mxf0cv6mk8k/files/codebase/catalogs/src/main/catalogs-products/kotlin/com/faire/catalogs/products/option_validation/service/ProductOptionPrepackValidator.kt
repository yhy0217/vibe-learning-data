package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationHelper
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates product options for prepack products.
 */
@TagProductArea(ProductArea.PREPACKS)
@Singleton
internal class ProductOptionPrepackValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val productOptionUpdateMask = validationContext.productOptionUpdateMask
        val existingProductOptionDetails = validationContext.existingProductOptionDetails ?: return

        if (
            productOptionUpdateMask.contains(BrandProductOptionUpdate::variations)
            && existingProductOptionDetails.soldInPrePacks
            && ProductVariationHelper.isUpdatingVariations(
                currentVariations = existingProductOptionDetails.variations,
                newVariations = productOption.variations,
            )
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "options",
                    type = PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED.localizationKey,
                    ),
                ),
            )
        }
    }
}
