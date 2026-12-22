package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.InternalProductOption

/**
 * Resolves the variations to send to Faire for product options that exist only on the Faire product (i.e. they have
 * no matching POS product option).
 *
 * Faire-only options are missing from the merged variation map when the POS product introduces a variation the
 * Faire-only option doesn't have yet; in that case the Faire-only option is backfilled with the first value of the
 * missing variation, since it has no POS-sourced value of its own to use.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object FaireOnlyProductOptionVariationResolver {
    fun resolve(
        faireOnlyProductOptions: List<InternalProductOption>,
        variationMap: ProductVariationMap,
        variationNamesMap: Map<String, String>,
    ): Map<Token<PRODUCT_OPTION>, List<ProductVariation>> {
        // The variation names map is keyed by POS variation names, but here we look it up with Faire variation names,
        // so match on the canonical form to tolerate Unicode normalization (NFC vs NFD) differences.
        val canonicalVariationNamesMap = VariationNameNormalizer.canonicalizeKeys(variationNamesMap)

        return faireOnlyProductOptions.associate { faireProductOption ->
            val optionVariations = faireProductOption.variations.map { variation ->
                val variationName = requireNotNull(variation.name) {
                    "Faire product option variation name should not be null"
                }
                ProductVariation(
                    name = canonicalVariationNamesMap.getValue(VariationNameNormalizer.canonicalize(variationName)),
                    value_ = requireNotNull(variation.value_) {
                        "Faire product option variation value should not be null"
                    },
                )
            }
            val optionVariationNames = optionVariations.mapToSet { it.name }

            // the Faire-only product option might miss variations from the POS product, in this case we include the new
            // variations and default to using the first variation value.
            val missingVariations = variationMap.entries.mapNotNull { entry ->
                if (entry.name !in optionVariationNames) {
                    ProductVariation(
                        name = entry.name,
                        value_ = entry.values.first(),
                    )
                } else {
                    null
                }
            }

            faireProductOption.token!!.toToken<PRODUCT_OPTION>() to (optionVariations + missingVariations)
        }
    }
}
