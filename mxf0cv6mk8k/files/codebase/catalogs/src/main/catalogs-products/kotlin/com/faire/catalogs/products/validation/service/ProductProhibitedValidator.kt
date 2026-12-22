package com.faire.catalogs.products.validation.service

import com.faire.catalogs.brand.safety.service.InternalProductReviewFetcher
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PROHIBITED_PRODUCT
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SAFETY)
@Singleton
internal class ProductProhibitedValidator @Inject constructor(
    stringTranslator: StringTranslator,
    private val internalProductReviewFetcher: InternalProductReviewFetcher,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidator.BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!shouldValidateIfProhibitedProduct(validationContext)) {
            return
        }

        val productToken = validationContext.productUpdate.token!!.toToken<PRODUCT>()
        if (internalProductReviewFetcher.hasUnpublishedAndHiddenProductReview(productToken)) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "lifecycleState",
                    type = PROHIBITED_PRODUCT,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, PROHIBITED_PRODUCT.localizationKey),
                ),
            )
        }
    }

    private fun shouldValidateIfProhibitedProduct(
        validationContext: BrandProductUpdateValidator.ValidationContext,
    ): Boolean {
        return validationContext.productUpdate.token != null &&
            isPublishingProduct(validationContext.productUpdate, validationContext.updateMask)
    }
}
