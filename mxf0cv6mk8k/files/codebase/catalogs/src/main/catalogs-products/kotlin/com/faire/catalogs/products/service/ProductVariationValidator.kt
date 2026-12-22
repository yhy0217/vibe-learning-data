package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.validation.service.BaseBrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.getDuplicateItems
import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationHelper
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_VARIATION_NAME
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_VARIATION_VALUE
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_CASE_INSENSITIVE_VARIATIONS_NAME
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_OPTIONS_FOR_A_VARIATION
import com.faire.product.exceptions.ProductValidationException.Type.MULTIPLE_OPTIONS_NEED_VARIATIONS
import com.faire.product.exceptions.ProductValidationException.Type.PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.product.exceptions.ProductValidationException.Type.VARIATION_MAP_MISSING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validate a proto version of ProductVariationMap against the product proto.
 * TODO(jack): This should produce a `ValidatedProductVariationMap`, consider updating interfaces to reflect it.
 * TODO(gaurav): Logic from [ProductVariationManager.validateProductVariationMap] should be moved here so we can
 * return a `ValidatedProductVariationMap`.
 */
@Singleton
internal class ProductVariationValidator @Inject constructor(
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {

    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        if (!validationContext.updateMask.contains(BrandProductUpdate::variationMap)) return

        val product = validationContext.productUpdate
        if (product.state == DELETED || product.lifecycleState == SOFT_DELETED) return

        validateProductVariations(product.toProductVariationData(), errorsBuilder)
    }

    /**
     * 1) A Product with one Option must either have variations or be named "default" with no Variations, all
     *      other Products must be multi-variant
     * 2) All Options must have a Variation for every key in the VariationMap
     *      & the combination of key-value pairs must be unique
     *
     * Note: do not assert that option name = var1/var2/var3 because that doesn't line up with localization
     */
    private fun validateProductVariations(
        product: ProductVariationData,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        val variationMap = product.variationMap
        if (variationMap == null) {
            errorsBuilder.add(
                ProductValidationException(
                    type = VARIATION_MAP_MISSING,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, VARIATION_MAP_MISSING.localizationKey),
                ),
            )

            // return early if the variation map is missing
            return
        }

        val productVariationMap = ProductVariationHelper.fillInEntryValues(variationMap)
        val sanitizedVariationMap = productVariationMap.getSanitizedVariationMap()
        val sanitizedVariationMapNames = sanitizedVariationMap.keys

        if (productVariationMap.entries.size != sanitizedVariationMapNames.size) {
            val productVariationEntryNames = productVariationMap.entries.map { it.name }
            errorsBuilder.add(
                ProductValidationException(
                    type = DUPLICATE_CASE_INSENSITIVE_VARIATIONS_NAME,
                    localizedMessage = LocalizedMessage(
                        localizationKey = "product.validation.variation_with_duplicate_case_insensitive_name",
                        productVariationEntryNames,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        "product.validation.variation_with_duplicate_case_insensitive_name",
                        productVariationEntryNames,
                    ),
                ),
            )

            // return early if there are duplicate case-insensitive variation names
            return
        }

        if (sanitizedVariationMapNames.any { it.isBlank() }) {
            errorsBuilder.add(
                ProductValidationException(
                    type = BLANK_VARIATION_NAME,
                    debugMessage = stringTranslator.get(LocaleKey.ENGLISH, BLANK_VARIATION_NAME.localizationKey),
                ),
            )
        }

        for (values in sanitizedVariationMap.values) {
            if (values.any { it.isBlank() }) {
                errorsBuilder.add(
                    ProductValidationException(
                        type = BLANK_VARIATION_VALUE,
                        debugMessage = stringTranslator.get(LocaleKey.ENGLISH, BLANK_VARIATION_VALUE.localizationKey),
                    ),
                )

                // return early if there are blank variation values
                return
            }
        }

        val nonDeletedOptions = product.options.filter { it.state != DELETED && it.lifecycleState != SOFT_DELETED }

        if (sanitizedVariationMapNames.isEmpty()) {
            when {
                nonDeletedOptions.isEmpty() -> {
                    errorsBuilder.add(
                        ProductValidationException(
                            fieldName = "options",
                            type = PRODUCT_NEEDS_AT_LEAST_ONE_OPTION,
                            debugMessage = stringTranslator.get(
                                localeKey = LocaleKey.ENGLISH,
                                key = PRODUCT_NEEDS_AT_LEAST_ONE_OPTION.localizationKey,
                            ),
                        ),
                    )
                    // return early if the product has no options
                    return
                }
                nonDeletedOptions.size > 1 -> {
                    errorsBuilder.add(
                        ProductValidationException(
                            type = MULTIPLE_OPTIONS_NEED_VARIATIONS,
                            debugMessage = stringTranslator.get(
                                localeKey = LocaleKey.ENGLISH,
                                key = MULTIPLE_OPTIONS_NEED_VARIATIONS.localizationKey,
                            ),
                        ),
                    )
                    // return early if the product has multiple options but variationMap is empty
                    return
                }
            }
        }

        val dedupedVariations = nonDeletedOptions.mapToSet { it.variations.toOrderedString() }
        if (nonDeletedOptions.size != dedupedVariations.size) {
            val variationStringsForDuplicateOptions = nonDeletedOptions.map { it.variations.toOrderedString() }
                .getDuplicateItems()
            errorsBuilder.add(
                ProductValidationException(
                    type = DUPLICATE_OPTIONS_FOR_A_VARIATION,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        DUPLICATE_OPTIONS_FOR_A_VARIATION.localizationKey,
                        variationStringsForDuplicateOptions,
                    ),
                ),
            )

            // return early if there are duplicate options
            return
        }

        for (option in nonDeletedOptions) {
            val sanitizedVariations = option.variations.toSanitizedProductVariations()
            val optionVariationNames = sanitizedVariations.mapToSet { it.name?.trim()?.lowercase() }
            if (optionVariationNames != sanitizedVariationMapNames) {
                throwBadRequestForVariationMap(
                    """
            ${product.productKey} has invalid variation structure for option ${sanitizedVariations.toHumanReadable()}!
            It requires a variation for each of: $sanitizedVariationMapNames
                    """.trimIndent(),
                )
            } else {
                for (variation in sanitizedVariations) {
                    val variationValues = sanitizedVariationMap.getValue(variation.name!!.trim())
                    if (!variationValues.contains(variation.value_?.trim())) {
                        throwBadRequestForVariationMap(
                            """
              ${product.productKey} has invalid variation structure for option ${sanitizedVariations.toHumanReadable()}!
              ${variation.toHumanReadable()} is not one of the values for ${variation.name}.
              Possible value are: $variationValues
                            """.trimIndent(),
                        )
                    }
                }
            }
        }
    }

    private fun throwBadRequestForVariationMap(message: String): Nothing {
        throw badRequest(message, fieldName = BrandProductUpdate::variationMap.name)
    }
}

// This subset of [ValidatedProductData] allows us to avoid adding some nasty module dependencies
internal class ProductVariationData(
    token: String?,
    name: String?,
    idempotenceToken: String?,
    val state: Product.State?,
    val lifecycleState: Product.LifecycleState?,
    val variationMap: ProductVariationMap?,
    val options: List<BrandProductOptionUpdate>,
) {
    val productKey = token ?: name ?: idempotenceToken
}

// Do all validation in lowercase because variation maps are case-insensitive
private fun ProductVariationMap.getSanitizedVariationMap(): Map<String, Set<String>> {
    return this.entries.associate { entry ->
        entry.name!!.trim().lowercase() to entry.entryValues
            .mapToSet { it.value_!!.trim().lowercase() }
    }
}

private fun List<ProductVariation>.toSanitizedProductVariations(): List<ProductVariation> {
    return this.map { variation ->
        ProductVariation(
            name = variation.name?.lowercase(),
            value_ = variation.value_?.lowercase(),
            type = variation.type,
        )
    }
}

private fun List<ProductVariation>.toOrderedString(): String {
    return this.sortedBy { it.name }.joinToString(",") { "${it.name}:${it.value_}" }
}

private fun Collection<ProductVariation>.toHumanReadable(): String {
    return joinToString(
        separator = ",",
        prefix = "[",
        postfix = "]",
        transform = {
            it.toHumanReadable()
        },
    )
}

private fun ProductVariation.toHumanReadable(): String = "$name:$value_"
