package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.localization.StringTranslator

internal abstract class BaseBrandProductOptionUpdateValidator constructor(
    protected val stringTranslator: StringTranslator,
) : BrandProductOptionUpdateValidator {

    override fun validate(
        validationContext: BrandProductOptionUpdateValidator.ValidationContext,
    ): BrandProductUpdateValidationErrors {
        val errorsBuilder = BrandProductUpdateValidationErrors.Builder()
        val validatedProductOptionDataBuilder = validationContext.validatedProductOptionDataBuilder
        validate(
            validationContext = validationContext,
            errorsBuilder = errorsBuilder,
            validatedProductOptionDataBuilder = validatedProductOptionDataBuilder,
        )
        return errorsBuilder.build()
    }

    protected abstract fun validate(
        validationContext: BrandProductOptionUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    )
}
