package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.product.BrandProductUpdate

/**
 * This is an interface for validating updates to a product.
 * Each implementation of the interface is expected to provide validation for certain fields of the
 * [BrandProductUpdate] proto. In most cases, the implementation will validate a group of fields
 * that are related to each other.
 *
 * Register your implementation in the [ProductValidator] class. There will be future step to
 * aggregate the implementation registrations into a set. More details see
 * https://docs.google.com/document/d/1Hv3kdFzGF7RU2XsvzXmdIvWdZEtWtLgiliiyEl3ndB8/edit?tab=t.0
 */
internal interface BrandProductUpdateValidator {
    /**
     * Validates the product update.
     *
     * @param validationContext the context that contains the product update details that should be validated
     * @return a list of validation errors, empty if the update is valid
     */
    fun validate(
        validationContext: ValidationContext,
    ): BrandProductUpdateValidationErrors

    /**
     * The context that contains the product update details that should be validated.
     *
     * @param productUpdate the product update to validate
     * @param updateMask the field mask for the update
     * @param validationFor the enum representing the phase in which the validation is being performed
     * @param productCreationSource the source of the product creation
     * @param validatedProductDataBuilder the builder for the resulting validated product data
     */
    data class ValidationContext(
        val productUpdate: BrandProductUpdate,
        val updateMask: FieldMaskTree<BrandProductUpdate>,
        val validationFor: ProductValidator.ValidationFor,
        val productCreationSource: ProductCreationSource?,
        val validatedProductDataBuilder: ValidatedProductData.Builder,
        val validatesExpiredOrderabilityDates: Boolean = true,
    )

    class BrandProductUpdateValidationErrors(
        private val errors: List<ProductValidationException>,
    ) : List<ProductValidationException> by errors {

        fun throwIfErrors() {
            if (isEmpty()) return

            val exception = first()
            for (otherException in subList(1, size)) {
                exception.addSuppressed(otherException)
            }
            throw exception
        }

        class Builder {
            // The order of the errors is important.
            private val errors = mutableListOf<ProductValidationException>()

            fun add(error: ProductValidationException?): Builder {
                if (error != null && error !in errors) {
                    errors.add(error)
                }
                return this
            }

            fun build(): BrandProductUpdateValidationErrors = BrandProductUpdateValidationErrors(errors)
        }
    }
}
