package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.INVALID_DISPLAY_PRODUCT
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@Singleton
internal class DisplayProductValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val updateMask = validationContext.updateMask
        val productUpdate = validationContext.productUpdate
        val productCreationSource = validationContext.productCreationSource

        if (!shouldValidate(updateMask, productUpdate)) return

        val invalidState = productUpdate.state != Product.State.DELETED
        val invalidLifecycleState = productUpdate.lifecycleState != Product.LifecycleState.SOFT_DELETED
        val invalidUnitMultiplier = productUpdate.unitMultiplier != 1L
        val invalidCreatedWith = productCreationSource != null &&
            productCreationSource.createdWith != BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY

        if (invalidState || invalidLifecycleState || invalidUnitMultiplier || invalidCreatedWith) {
            // This whole check is mostly a sanity check, so there doesn't need to be a localized debug message
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "merchandisingType",
                    type = INVALID_DISPLAY_PRODUCT,
                ),
            )
        }
    }

    private fun shouldValidate(
        updateMask: FieldMaskTree<BrandProductUpdate>,
        productUpdate: BrandProductUpdate,
    ): Boolean {
        if (!(
                updateMask.contains(BrandProductUpdate::merchandisingType) &&
                    updateMask.contains(BrandProductUpdate::lifecycleState) &&
                    updateMask.contains(BrandProductUpdate::unitMultiplier)
                )
        ) {
            return false
        }

        return productUpdate.merchandisingType == DISPLAY
    }
}
