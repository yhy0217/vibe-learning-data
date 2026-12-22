package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.product.isPreorderOnly
import com.faire.layout.retailer_assistant.RetailerAssistantBrandTokensHidingPreordersProducer.BrandTokensHidingPreorders
import com.faire.layout.retailer_assistant.RetailerAssistantProductStateLoader.ProductState
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.ProductPageOptionsResolver
import com.faire.product_detail_page.producers.PrepacksProducer.PrepacksData
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Resolves each returnable candidate into the product the product page shows: delisted products and, where the
 * brand hides preorders, preorder-only products are dropped, and options are filtered the way the product page
 * filters them.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantPageProductsProducer @Inject constructor(
    private val productPageOptionsResolver: ProductPageOptionsResolver,
) : Producer {
    @Produces
    fun produces(
        candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>,
        state: ProductState,
        @BrandTokensHidingPreorders brandTokensHidingPreorders: Set<Token<BRAND>>,
        prepacksByProductToken: Map<Token<PRODUCT>, PrepacksData>,
        availableUnits: RetailerAssistantAvailableUnits,
    ): Map<Token<PRODUCT>, RetailerAssistantPageProduct> {
        return candidatesByToken.mapNotNull { (productToken, product) ->
            val orderabilityCounts = state.orderabilityCountsByProductToken[productToken]
            val hidesPreorders = product.brandToken!!.toToken<BRAND>() in brandTokensHidingPreorders
            if (productToken in state.delistedProductTokens || (hidesPreorders && orderabilityCounts.isPreorderOnly())) {
                return@mapNotNull null
            }
            val options = productPageOptionsResolver.resolveVisibleOptions(
                product = product,
                productOrderabilityCounts = orderabilityCounts,
                prepacksData = prepacksByProductToken.getValue(productToken),
                productPrepackSettings = state.prepackSettingsByProductToken.getValue(productToken),
                inventoryQuantities = availableUnits.forProduct(productToken),
                shouldHidePreorderableProduct = hidesPreorders,
            )
            options
                .takeIf { it.isNotEmpty() }
                ?.let { productToken to RetailerAssistantPageProduct(product, availableUnits.fill(it)) }
        }.toMap()
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class PageProducts
}
