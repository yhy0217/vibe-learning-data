package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.TAXONOMY_TYPE_IS_MISSING
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

@TagProductArea(ProductArea.TAXONOMY)
@Singleton
internal class ProductTaxonomyTypeValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!shouldValidateTaxonomyType(validationContext)) {
            return
        }

        val productUpdate = validationContext.productUpdate
        val productCreationSource = validationContext.productCreationSource
        val isProductEditor = productCreationSource?.createdWith == BRAND_PORTAL_SINGLE_PRODUCT
        if (productUpdate.taxonomyType == null || productUpdate.taxonomyType!!.isEmpty()) {
            if (isProductEditor) {
                errorsBuilder.add(
                    ProductValidationException(
                        fieldName = "taxonomyType",
                        type = TAXONOMY_TYPE_IS_MISSING,
                        debugMessage = stringTranslator.get(
                            LocaleKey.ENGLISH,
                            TAXONOMY_TYPE_IS_MISSING.localizationKey,
                        ),
                    ),
                )
            } else {
                logger.warn(
                    "Cannot create a product without a taxonomy type." +
                        " token: ${productUpdate.token}; source: $productCreationSource",
                )
            }
        }
    }

    private fun shouldValidateTaxonomyType(
        validationContext: BrandProductUpdateValidator.ValidationContext,
    ): Boolean {
        return isPublishingProduct(validationContext.productUpdate, validationContext.updateMask)
            && validationContext.updateMask.contains(BrandProductUpdate::taxonomyType)
    }

    private fun TaxonomyType.isEmpty(): Boolean {
        return token == null &&
            name == null &&
            cleanName == null &&
            targetCustomer == null &&
            targetCustomerDisplayName == null
    }
}
