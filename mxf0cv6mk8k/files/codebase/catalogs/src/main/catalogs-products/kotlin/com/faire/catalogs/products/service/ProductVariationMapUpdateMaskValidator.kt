@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.EntryName
import com.faire.product.ProductVariationHelper
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

private const val VARIATION_MAP_REQUIRES_OPTION_VARIATIONS_MASK =
    "Cannot update variationMap without updating variations for all options"

internal object ProductVariationMapUpdateMaskValidator {
    fun validateForVariationMapUpdate(
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        requestedVariationMap: ProductVariationMap?,
        currentVariationValuesByEntryName: Map<EntryName, List<String>>,
        options: List<ValidatedProductOptionData>,
        requestedExistingOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        if (!productUpdateMask.contains(BrandProductUpdate::variationMap)) {
            return
        }

        if (
            requestedVariationMap != null &&
            !changesEntryNamesOrValues(requestedVariationMap, currentVariationValuesByEntryName)
        ) {
            return
        }

        val missingOptionVariationsMask = !productUpdateMask.contains(BrandProductUpdate::options) ||
            options.any { validatedOption ->
                val optionToken = validatedOption.option.token?.toToken<PRODUCT_OPTION>()
                val isRequested = optionToken == null || optionToken in requestedExistingOptionTokens
                isRequested &&
                    validatedOption.option.state != DELETED &&
                    validatedOption.option.lifecycleState != SOFT_DELETED &&
                    !validatedOption.updateMask.contains(BrandProductOptionUpdate::variations)
            }

        if (missingOptionVariationsMask) {
            throw badRequest(VARIATION_MAP_REQUIRES_OPTION_VARIATIONS_MASK)
        }
    }

    private fun changesEntryNamesOrValues(
        requestedVariationMap: ProductVariationMap,
        currentVariationValuesByEntryName: Map<EntryName, List<String>>,
    ): Boolean {
        val requestedEntries = ProductVariationHelper.fillInEntryValues(requestedVariationMap).entries
        val requestedValuesByEntryName = requestedEntries.associate { entry ->
            val entryName = entry.name?.trimToNull() ?: return true
            EntryName(entryName) to entry.entryValues.map { it.value_?.trim() }
        }
        return requestedValuesByEntryName.size != requestedEntries.size ||
            requestedValuesByEntryName != currentVariationValuesByEntryName
    }
}
