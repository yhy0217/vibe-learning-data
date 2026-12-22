package com.faire.catalogs.products.validation.service

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.hasSizeVariation
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CASE_QUANTITY_NON_POSITIVE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_TOO_LARGE
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PREPACKS)
@Singleton
internal class ProductMinimumOrderQuantityValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val product = validationContext.productUpdate
        val updateMask = validationContext.updateMask

        if (!shouldValidate(product, updateMask)) return

        val sellingMethods = extractSellingMethods(product, updateMask)

        validateCaseSizing(sellingMethods, errorsBuilder)
        validatePerStyleMinimumOrderQuantity(updateMask, product, sellingMethods, errorsBuilder)
        validatePerOptionMinimumOrderQuantity(sellingMethods, errorsBuilder)
    }

    private fun shouldValidate(product: BrandProductUpdate, updateMask: FieldMaskTree<BrandProductUpdate>): Boolean {
        return updateMask.contains(BrandProductUpdate::lifecycleState) && product.lifecycleState != DRAFT
    }

    private fun validateCaseSizing(
        sellingMethods: ProductSellingMethodUpdates,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        // This is weird when ALL_FIELDS are set in the update mask. This check expects that the unitMultiplier, or also
        // called the case sizing, be set even if the selling method is not case packed. Right now, the clients set the
        // value of this field as 1 when the selling method is not case packed.

        // We are deliberately not directly checking sellingMethods.isValidCasePack() here because we want to
        // check if the case pack is being updated or not. If the case pack is not being updated, we don't
        // want to throw an error.
        if (sellingMethods.casePack != null && !sellingMethods.casePack.isValid()) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "unitMultiplier",
                    type = CASE_QUANTITY_NON_POSITIVE,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, CASE_QUANTITY_NON_POSITIVE.localizationKey),
                ),
            )
        }
    }

    private fun validatePerStyleMinimumOrderQuantity(
        updateMask: FieldMaskTree<BrandProductUpdate>,
        product: BrandProductUpdate,
        sellingMethods: ProductSellingMethodUpdates,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        if (!updateMask.contains(BrandProductUpdate::perStyleMinOrderQuantity)) return

        val perStyleMinOrderQuantity = sellingMethods.perStyleMinOrderQuantity?.quantity

        if (perStyleMinOrderQuantity != null && perStyleMinOrderQuantity < 0) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "perStyleMinOrderQuantity",
                    type = MIN_ORDER_QTY_CANNOT_BE_NEGATIVE,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, MIN_ORDER_QTY_CANNOT_BE_NEGATIVE.localizationKey),
                ),
            )
        }

        // Since a "style" is defined as the non-size variations, per style MOQ (aka open sizing)
        // only makes sense for products that have a size variation

        if (!sellingMethods.isValidPerStyleMinOrderQuantity()) return

        // This check is weird when ALL_FIELDS are set in the update mask. If the product doesn't contain any variation,
        // the updateMask will still be set for the [variationMap] field. When this happens, the logic in
        // [product.hasSizeVariation] should thrown NPE. But it doesn't currently because the client sets the
        // [variationMap] to an empty map.
        if (updateMask.contains(BrandProductUpdate::variationMap) && !product.hasSizeVariation()) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "perStyleMinOrderQuantity",
                    type = OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS.localizationKey,
                    ),
                ),
            )
        }

        // Per-style MOQ is mutually exclusive with selling by cases and per-option MOQ in brand portal
        // Why are we checking if both the [unitMultiplier] and [minOrderQuantity] are set in the update mask?
        // Should this check be split into two separate checks? One for [unitMultiplier] and the other for
        // [minOrderQuantity]?
        if (sellingMethods.isCasePackOfMoreThanOne() || sellingMethods.isValidPerOptionMinOrderQuantity()) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "perStyleMinOrderQuantity",
                    type = OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING.localizationKey,
                    ),
                ),
            )
        }
    }

    private fun validatePerOptionMinimumOrderQuantity(
        sellingMethods: ProductSellingMethodUpdates,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        val perOptionMinOrderQuantity = sellingMethods.perOptionMinOrderQuantity?.quantity ?: return

        // Should we perform this check after ensuring [minOrderQuantity] is within the range [0, Int.MAX_VALUE]?
        if (sellingMethods.isValidCasePack()
            && perOptionMinOrderQuantity % sellingMethods.casePack!!.quantity!! != 0L
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "minOrderQuantity",
                    type = MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER.localizationKey,
                    ),
                ),
            )
        }

        if (perOptionMinOrderQuantity < 0) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "minOrderQuantity",
                    type = MIN_ORDER_QTY_CANNOT_BE_NEGATIVE,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        MIN_ORDER_QTY_CANNOT_BE_NEGATIVE.localizationKey,
                    ),
                ),
            )
        }

        if (perOptionMinOrderQuantity > Int.MAX_VALUE) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "minOrderQuantity",
                    type = MIN_ORDER_QTY_TOO_LARGE,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, MIN_ORDER_QTY_TOO_LARGE.localizationKey),
                ),
            )
        }
    }

    private fun extractSellingMethods(
        product: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ): ProductSellingMethodUpdates {
        return ProductSellingMethodUpdates(
            casePack = SellingMethod.CasePack(product.unitMultiplier).takeIf {
                updateMask.contains(BrandProductUpdate::unitMultiplier)
            },
            perOptionMinOrderQuantity = SellingMethod.PerOptionMinOrderQuantity(product.minOrderQuantity).takeIf {
                updateMask.contains(BrandProductUpdate::minOrderQuantity)
            },
            perStyleMinOrderQuantity = SellingMethod.PerStyleMinOrderQuantity(product.perStyleMinOrderQuantity).takeIf {
                updateMask.contains(BrandProductUpdate::perStyleMinOrderQuantity)
            },
        )
    }

    private data class ProductSellingMethodUpdates(
        val casePack: SellingMethod.CasePack?,
        val perStyleMinOrderQuantity: SellingMethod.PerStyleMinOrderQuantity?,
        val perOptionMinOrderQuantity: SellingMethod.PerOptionMinOrderQuantity?,
    ) {
        fun isValidCasePack(): Boolean = casePack != null && casePack.isValid()
        fun isValidPerStyleMinOrderQuantity(): Boolean = perStyleMinOrderQuantity != null
            && perStyleMinOrderQuantity.isValid()

        fun isValidPerOptionMinOrderQuantity(): Boolean = perOptionMinOrderQuantity != null
            && perOptionMinOrderQuantity.isValid()

        fun isCasePackOfMoreThanOne(): Boolean = casePack != null && casePack.isValid() && casePack.quantity!! > 1
    }

    sealed interface SellingMethod {
        val quantity: Long?
        fun isValid(): Boolean = quantity != null && quantity!! > 0

        @JvmInline
        value class CasePack(override val quantity: Long?) : SellingMethod

        @JvmInline
        value class PerStyleMinOrderQuantity(override val quantity: Long?) : SellingMethod

        @JvmInline
        value class PerOptionMinOrderQuantity(override val quantity: Long?) : SellingMethod
    }
}
