package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage

internal abstract class BaseBrandProductUpdateValidator constructor(
    protected val stringTranslator: StringTranslator,
) : BrandProductUpdateValidator {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
    ): BrandProductUpdateValidationErrors {
        val errorsBuilder = BrandProductUpdateValidationErrors.Builder()
        val validatedProductDataBuilder = validationContext.validatedProductDataBuilder
        validate(validationContext, errorsBuilder, validatedProductDataBuilder)
        return errorsBuilder.build()
    }

    protected abstract fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    )

    protected fun isPublishingProduct(
        productUpdate: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ): Boolean {
        return updateMask.contains(BrandProductUpdate::lifecycleState)
            && productUpdate.lifecycleState == PUBLISHED
    }

    /**
     * Helper function to construct a ProductValidationException with localized messages.
     *
     * @param type The validation exception type
     * @param localizationParams Optional parameters for message localization
     * @return A ProductValidationException with properly constructed localized and debug messages
     */
    protected fun productValidationException(
        type: ProductValidationException.Type,
        vararg localizationParams: Any,
    ): ProductValidationException {
        return ProductValidationException(
            type = type,
            localizedMessage = LocalizedMessage(
                localizationKey = type.localizationKey,
                *localizationParams,
            ),
            debugMessage = stringTranslator.get(
                LocaleKey.ENGLISH,
                type.localizationKey,
                *localizationParams,
            ),
        )
    }
}
