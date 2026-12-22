package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader.ProductAndBrand
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization.DescriptionCapitalizationState.OFF
import com.faire.product.AutoCapitalizationFactory
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class BrandPageSearchSuggestionCapitalizationProducer @Inject constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
    private val autoCapitalizationFactory: AutoCapitalizationFactory<ProductAndBrand, LayoutAutoCapitalizationFactoryDataLoader>,
) : Producer {
    override val timeout: Duration? = Duration.ofMillis(50)

    @Produces
    fun produce(
        @BrandPageSearchSuggestionsProducts products: Result<Map<Token<PRODUCT>, LayoutProduct>>,
        @BrandPageSearchSuggestionsBrand brand: Result<LayoutBrand?>,
    ): Map<Token<PRODUCT>, String> {
        val resolvedProducts = products.getOrElse { return mapOf() }
        val resolvedBrand = brand.getOrNull()
        if (resolvedProducts.isEmpty() || resolvedBrand == null) {
            return mapOf()
        }

        return computeCapitalizedNames(resolvedProducts, resolvedBrand)
    }

    private fun computeCapitalizedNames(
        products: Map<Token<PRODUCT>, LayoutProduct>,
        brand: LayoutBrand,
    ): Map<Token<PRODUCT>, String> {
        val localizedData = localizedProductDataProvider.getLocalizedData(products.keys.toList(), LocaleKey.ENGLISH)

        val productsAndBrands = products.entries.mapToSet { (token, product) ->
            ProductAndBrand(
                product = product,
                productLocalizedData = localizedData[token],
                brand = brand,
            )
        }
        val autoCapitalization = autoCapitalizationFactory.computeCapitalization(
            products = productsAndBrands,
            retailerToken = null,
            shouldLoadDescription = false,
        )

        return products.keys.asSequence()
            .filter { autoCapitalization.canCapitalizeProduct(it) }
            .associateWith { productToken ->
                autoCapitalization.capitalize(
                    productToken = productToken,
                    capitalizeName = true,
                    capitalizeDescription = OFF,
                ).name
            }
    }
}
