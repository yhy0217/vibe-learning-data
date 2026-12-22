package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.product.exceptions.ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This validator validates that a non-deleted product has at least one option.
 */
@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductOptionsCountValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val updateMask = validationContext.updateMask
        val productUpdate = validationContext.productUpdate

        if (!updateMask.contains(BrandProductUpdate::lifecycleState)
            || !updateMask.contains(BrandProductUpdate::options)
            || productUpdate.options.isNotEmpty()
        ) {
            return
        }

        when (productUpdate.lifecycleState) {
            PUBLISHED -> {
                errorsBuilder.add(
                    ProductValidationException(
                        fieldName = "options",
                        type = PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION,
                        debugMessage = stringTranslator.get(
                            localeKey = ENGLISH,
                            key = PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION.localizationKey,
                        ),
                    ),
                )
            }

            null, DRAFT, UNPUBLISHED -> {
                errorsBuilder.add(
                    ProductValidationException(
                        fieldName = "options",
                        type = PRODUCT_NEEDS_AT_LEAST_ONE_OPTION,
                        debugMessage = stringTranslator.get(
                            localeKey = ENGLISH,
                            key = PRODUCT_NEEDS_AT_LEAST_ONE_OPTION.localizationKey,
                        ),
                    ),
                )
            }

            SOFT_DELETED -> {
                // No need to validate if the product is being deleted.
            }
        }
    }
}
