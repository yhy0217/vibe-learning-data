package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.isPreorder
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates preorder details for product options.
 */
@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class ProductOptionPreorderDetailsValidator @Inject internal constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val product = validationContext.productUpdateDetails
        val productOptionUpdateMask = validationContext.productOptionUpdateMask
        val productUpdateMask = validationContext.productUpdateMask

        if (
            !shouldValidate(
                productUpdateMask = productUpdateMask,
                productOption = productOption,
                product = product,
            )
        ) {
            return
        }

        if (
            productOptionUpdateMask.contains(BrandProductOptionUpdate::backorderedUntilDate)
            && productOption.backorderedUntilDate != null
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    type = PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        PRE_ORDERABLE_CANNOT_BE_BACKORDERED.localizationKey,
                    ),
                ),
            )
        }
        if (
            productOptionUpdateMask.contains(BrandProductOptionUpdate::expectedShipDate)
            && productOption.expectedShipDate == null
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    type = PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE.localizationKey,
                    ),
                ),
            )
        }
    }

    private fun shouldValidate(
        productOption: BrandProductOptionUpdate,
        product: ProductUpdateDetails,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
    ): Boolean {
        val isOptionPreorderable = productOption.isPreorder()
        val isProductNonDraft = productUpdateMask.contains(BrandProductUpdate::lifecycleState)
            && product.lifecycleState != DRAFT
        val isProductNonCustom = product.merchandisingType != CUSTOM
        val isProductOptionNonDraft = productOption.lifecycleState != DRAFT

        return isOptionPreorderable && isProductNonDraft && isProductNonCustom && isProductOptionNonDraft
    }
}
