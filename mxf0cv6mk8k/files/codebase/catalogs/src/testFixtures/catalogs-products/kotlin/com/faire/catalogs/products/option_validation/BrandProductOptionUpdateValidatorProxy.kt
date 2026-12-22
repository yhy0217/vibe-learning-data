package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ExistingProductOptionDetails
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

internal class BrandProductOptionUpdateValidatorProxy(
    private val validator: BrandProductOptionUpdateValidator,
) : BrandProductOptionUpdateValidator by validator {
    fun validate(
        productOptionUpdate: BrandProductOptionUpdate,
        productUpdateDetails: ProductUpdateDetails,
        productOptionUpdateMask: FieldMaskTree<BrandProductOptionUpdate>,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        existingProductOptionDetails: ExistingProductOptionDetails? = ExistingProductOptionDetails(
            variations = listOf(),
            soldInPrePacks = false,
        ),
        validationFor: ProductValidator.ValidationFor = ProductValidator.ValidationFor.PRE_UPDATE,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = productOptionUpdateMask,
        ),
        validatesExpiredOrderabilityDates: Boolean = true,
    ): BrandProductUpdateValidationErrors {
        return validate(
            validationContext = ValidationContext(
                productOptionUpdate = productOptionUpdate,
                productUpdateDetails = productUpdateDetails,
                productOptionUpdateMask = productOptionUpdateMask,
                productUpdateMask = productUpdateMask,
                existingProductOptionDetails = existingProductOptionDetails,
                validationFor = validationFor,
                validatedProductOptionDataBuilder = validatedProductOptionDataBuilder,
                validatesExpiredOrderabilityDates = validatesExpiredOrderabilityDates,
            ),
        )
    }
}
