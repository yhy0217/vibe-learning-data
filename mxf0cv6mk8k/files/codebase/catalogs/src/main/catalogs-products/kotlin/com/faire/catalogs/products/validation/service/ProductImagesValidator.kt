package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductImagesValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (validationContext.productUpdate.images.count { it.type == Image.Type.HERO } > 1) {
            logger.info {
                "[HeroImage] More than one hero image found in product validation. " +
                    "${validationContext.validationFor.name}"
            }
        }

        if (shouldValidateImagesCount(validationContext) && validationContext.productUpdate.images.isEmpty()) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "images",
                    type = PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE.localizationKey,
                    ),
                ),
            )
        }
    }

    private fun shouldValidateImagesCount(
        context: BrandProductUpdateValidator.ValidationContext,
    ): Boolean {
        /*
         * Images are allowed to be empty on update requests, since we merge them with the existing images.
         * So we can only validate post merge or when creating product.
         */
        return isPublishingProduct(context.productUpdate, context.updateMask)
            && context.updateMask.contains(BrandProductUpdate::images)
            && context.validationFor != ProductValidator.ValidationFor.PRE_UPDATE
    }
}
