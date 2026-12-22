package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.PRODUCT_AUTO_CAPITALIZATION_PRODUCER_BATCH_SIZE
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader.ProductAndBrand
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalization.DescriptionCapitalizationState.ALL_UPPER_OR_LOWER_CASE_ONLY
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutProductAutoCapitalizationValuesProducer @Inject internal constructor(
    private val settings: Settings,
    private val factory: AutoCapitalizationFactory<ProductAndBrand, LayoutAutoCapitalizationFactoryDataLoader>,
) : Producer {
    @Produces
    fun produces(
        @Batched(PRODUCT_AUTO_CAPITALIZATION_PRODUCER_BATCH_SIZE) @InitialProducts products: List<LayoutProduct>,
        layoutBrands: List<LayoutBrand>,
        productLocalizedData: Map<Token<PRODUCT>, LocalizedData>,
        sessionData: SessionData,
    ): Map<Token<PRODUCT>, AutoCapitalization.Values> {
        val brandsByTokenString = layoutBrands.associateBy { it.token!! }
        val productTokens = products.map { it.token!!.toToken<PRODUCT>() }
        val productsAndBrands = products.mapToSet { product ->
            ProductAndBrand(
                product = product,
                productLocalizedData = productLocalizedData[product.token!!.toToken()],
                brand = brandsByTokenString.getValue(product.brandToken!!),
            )
        }
        val retailerToken = sessionData.retailerToken
        val autoCapitalization = factory.computeCapitalization(
            products = productsAndBrands,
            retailerToken = retailerToken,
            shouldLoadDescription = false,
        )
        val capitalizeProductNames = retailerToken != null
            && settings.get(retailerToken, PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613)
        return productTokens.asSequence()
            .filter { autoCapitalization.canCapitalizeProduct(it) }
            .associateWith { productToken ->
                autoCapitalization.capitalize(
                    productToken = productToken,
                    capitalizeName = capitalizeProductNames,
                    capitalizeDescription = ALL_UPPER_OR_LOWER_CASE_ONLY,
                )
            }
    }
}
