package com.faire.catalogs.products.validation

import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.toValidatedProductDataBuilder
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.ProductCreationSource
import com.faire.proto.product.BrandProductUpdate

internal class BrandProductUpdateValidatorProxy(
    private val validator: BrandProductUpdateValidator,
) : BrandProductUpdateValidator by validator {
    fun validate(
        productUpdate: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        validationFor: ProductValidator.ValidationFor = ProductValidator.ValidationFor.PRE_CREATE,
        productCreationSource: ProductCreationSource? = null,
    ): BrandProductUpdateValidationErrors {
        return validate(
            validationContext = ValidationContext(
                productUpdate = productUpdate,
                updateMask = updateMask,
                validationFor = validationFor,
                productCreationSource = productCreationSource,
                validatedProductDataBuilder = productUpdate.toValidatedProductDataBuilder(),
            ),
        )
    }
}
