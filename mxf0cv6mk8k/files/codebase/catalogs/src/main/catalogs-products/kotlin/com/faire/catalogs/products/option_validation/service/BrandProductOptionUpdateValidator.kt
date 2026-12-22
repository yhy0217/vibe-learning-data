package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

/**
 * This is an interface for validating updates to a single product option.
 * Each implementation of the interface is expected to provide validation for certain fields of the
 * [BrandProductOptionUpdate] proto. In most cases, the implementation will validate a group of fields
 * that are related to each other.
 */
internal interface BrandProductOptionUpdateValidator {
    /**
     * Validates the product option update.
     *
     * @param validationContext the context that contains the product option update details that should be validated
     * @return a list of validation errors, empty if the update is valid
     */
    fun validate(
        validationContext: ValidationContext,
    ): BrandProductUpdateValidationErrors

    /**
     * The context that contains the product option update details that should be validated.
     *
     * @param productOptionUpdate the product option update that should be validated
     * @param productUpdateDetails details about the product the product option belongs to
     * @param productOptionUpdateMask the field mask for the product option update
     * @param productUpdateMask the field mask for the product update
     * @param existingProductOptionDetails details about the existing product option that is being updated
     * @param validationFor the enum representing the phase in which the validation is being performed
     * @param validatedProductOptionDataBuilder the builder for the resulting validated product option data
     */
    data class ValidationContext(
        val productOptionUpdate: BrandProductOptionUpdate,
        val productUpdateDetails: ProductUpdateDetails,
        val productOptionUpdateMask: FieldMaskTree<BrandProductOptionUpdate>,
        val productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        val existingProductOptionDetails: ExistingProductOptionDetails?,
        val validationFor: ProductValidator.ValidationFor,
        val validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
        val validatesExpiredOrderabilityDates: Boolean = true,
    )

    data class ExistingProductOptionDetails(
        val variations: List<ProductVariation>,
        val soldInPrePacks: Boolean,
    )

    data class ProductUpdateDetails(
        val brandToken: Token<BRAND>,
        val lifecycleState: Product.LifecycleState?,
        val state: Product.State?,
        val merchandisingType: Product.MerchandisingType?,
        val preorderable: Boolean?,
        val keepActivePastOrderByDate: Boolean?,
    )
}

internal fun BrandProductUpdate.toProductUpdateDetails(): BrandProductOptionUpdateValidator.ProductUpdateDetails {
    return BrandProductOptionUpdateValidator.ProductUpdateDetails(
        brandToken = brandToken!!.toToken(),
        lifecycleState = lifecycleState,
        state = state,
        merchandisingType = merchandisingType,
        preorderable = preorderable,
        keepActivePastOrderByDate = keepActivePastOrderByDate,
    )
}
