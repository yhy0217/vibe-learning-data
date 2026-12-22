package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.PosVariation

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)

internal object FaireProductOptionVariationMatcher {
    fun hasNoUnmatchedFaireOptionWithTheSameVariations(
        posVariations: Set<PosVariation>,
        internalFaireProduct: InternalProduct,
        matchedFaireBrandProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        val undeletedInternalOptions = internalFaireProduct.options.filter { it.lifecycleState != SOFT_DELETED }
        if (undeletedInternalOptions.size > 1 && internalFaireProduct.variationMap?.entries.isNullOrEmpty()) {
            // Unlikely to happen in production, but helps ensuring our tests setup the product variations correctly
            logger.error("Product ${internalFaireProduct.token} variations state is invalid in catalogs")
            return true
        }

        val internalFaireProductOption = findUnmatchedOptionForPosVariationsOrNull(
            posVariations,
            internalFaireProduct,
            undeletedInternalOptions,
            matchedFaireBrandProductOptionTokens,
        )

        return internalFaireProductOption == null
    }

    private fun findUnmatchedOptionForPosVariationsOrNull(
        posVariations: Set<PosVariation>,
        internalFaireProduct: InternalProduct,
        undeletedInternalOptions: List<InternalProductOption>,
        matchedFaireBrandProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): InternalProductOption? {
        val faireVariationNames = undeletedInternalOptions
            .flatMap { option -> option.variations }
            .mapToSet { variation -> variation.name }
        val posVariationsOnFaire = posVariations.filter { it.name in faireVariationNames }.toSet()

        return internalFaireProduct.options.asSequence()
            .filter { it.lifecycleState != SOFT_DELETED }
            .filter { it.token?.toToken<PRODUCT_OPTION>() !in matchedFaireBrandProductOptionTokens }
            .firstOrNull { internalFaireOption ->
                val faireOptionVariations = internalFaireOption.variations.mapToSet { PosVariation(it.name, it.value_) }
                posVariationsOnFaire == faireOptionVariations
            }
    }
}
