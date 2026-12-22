package com.faire.layout.retailer_assistant

import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout.retailer_assistant.RetailerAssistantBrandTokensHidingPreordersProducer.BrandTokensHidingPreorders
import com.faire.layout.retailer_assistant.RetailerAssistantCategoryPathsProducer.CategoryPathsByTaxonomyTypeToken
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantOptionPricer.ProductPricing
import com.faire.layout.retailer_assistant.RetailerAssistantOrderedBrandTokensProducer.OrderedBrandTokens
import com.faire.layout.retailer_assistant.RetailerAssistantProductStateLoader.ProductState
import com.faire.layout.retailer_assistant.RetailerAssistantProductTextLoader.ProductText
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.LayoutProductVariationTranslator
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductsProducer @Inject constructor(
    private val deliveryEstimator: RetailerAssistantDeliveryEstimator,
) : Producer {
    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        @VisiblePageProducts pageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
        pricingByProductToken: Map<Token<PRODUCT>, ProductPricing>,
        text: ProductText,
        state: ProductState,
        @BrandTokensHidingPreorders brandTokensHidingPreorders: Set<Token<BRAND>>,
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
        localizedDataByProductToken: Map<Token<PRODUCT>, LocalizedData>,
        @CategoryPathsByTaxonomyTypeToken categoryPathsByTaxonomyTypeToken: Map<String, String>,
        @OrderedBrandTokens orderedBrandTokens: Set<Token<BRAND>>,
        deliveryContext: RetailerAssistantDeliveryContext,
        productBadges: Result<Map<Token<PRODUCT>, List<BadgeType>>>,
        productBiSignals: Result<Map<Token<PRODUCT>, ProductBISignalsEntry>>,
    ): List<RetailerAssistantProduct> {
        if (pageProductsByToken.isEmpty()) return listOf()

        val badgesByProductToken = RetailerAssistantLoaderResults.getOrRecordIncompleteBatch(
            productBadges,
            Loader.PRODUCT_BADGES,
            pageProductsByToken.keys,
        )
        val biSignalsByProductToken = RetailerAssistantLoaderResults.getOrRecordIncompleteBatch(
            productBiSignals,
            Loader.PRODUCT_BI_SIGNALS,
            pageProductsByToken.keys,
        )

        return pageProductsByToken.map { (productToken, pageProduct) ->
            val product = pageProduct.product
            val orderabilityCounts = state.orderabilityCountsByProductToken[productToken]
            val brandToken = product.brandToken!!.toToken<BRAND>()
            val brand = activeBrandsByToken.getValue(brandToken)
            val leadTime = ProductLeadTimeBoundsResolver.resolveEffectiveLeadTime(
                brandLowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
                brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
                brandLeadTimeDays = brand.leadTimeDays,
                productLeadTimeConfig = state.leadTimeOverridesByProductToken[productToken],
            )
            val hidesPreorders = brandToken in brandTokensHidingPreorders
            val localizedPageProduct = translateOptionVariations(productToken, pageProduct, text)
            RetailerAssistantProductRecordAssembler.toProduct(
                pageProduct = localizedPageProduct,
                brand = brand,
                localizedData = localizedDataByProductToken[productToken],
                taxonomyType = RetailerAssistantProductTextLoader.localizedTaxonomyType(text, product),
                attributes = text.attributesByProductToken[productToken].orEmpty(),
                categoryPathIdentifier = product.taxonomyType?.token?.let { categoryPathsByTaxonomyTypeToken[it] },
                pricing = pricingByProductToken.getValue(productToken),
                leadTime = leadTime,
                preorderShipWindow = deliveryEstimator.preorderShipWindow(product, orderabilityCounts, hidesPreorders),
                maxOptionsPerProduct = request.maxOptionsPerProductOrDefault,
                freeReturnsOnFirstOrder = RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(
                    product = product,
                    brandToken = brandToken,
                    orderedBrandTokens = orderedBrandTokens,
                ),
                deliveryEstimate = deliveryEstimator.estimateProduct(
                    product = product,
                    orderabilityCounts = orderabilityCounts,
                    brand = brand,
                    leadTime = leadTime,
                    hidesPreorders = hidesPreorders,
                    context = deliveryContext,
                ),
                badgeTypes = badgesByProductToken?.get(productToken),
                biSignals = biSignalsByProductToken?.get(productToken),
            )
        }
    }

    private fun translateOptionVariations(
        productToken: Token<PRODUCT>,
        pageProduct: RetailerAssistantPageProduct,
        text: ProductText,
    ): RetailerAssistantPageProduct {
        val stringIds = text.variationStringIdsByProductToken[productToken] ?: return pageProduct
        val translatedOptions = LayoutProductVariationTranslator.translateOptions(
            options = pageProduct.options,
            stringIds = stringIds,
            translations = text.variationTranslations,
        )
        return pageProduct.copy(options = translatedOptions)
    }
}
