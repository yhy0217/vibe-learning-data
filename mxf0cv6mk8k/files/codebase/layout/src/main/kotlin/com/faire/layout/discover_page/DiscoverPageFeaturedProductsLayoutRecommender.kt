package com.faire.layout.discover_page

import com.faire.address.Country
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.recommendations.SimilarProductsFromCountrySearcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val FEATURED_PRODUCTS_MAX_PRODUCTS = 6

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageFeaturedProductsLayoutRecommender @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val similarProductsFromCountrySearcher: SimilarProductsFromCountrySearcher,
) : GlobalLayoutRecommender() {

    override val config = RecommenderConfig(
        minTileOverride = 1,
        shuffleTokens = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                // Note: This is now overridden on FE
                mainText = layoutElementTranslator.get("layout.discover_page_featured_products.main_title"),
                type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                placement = LayoutElement.Placement.BELOW_TITLE,
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val featuredProductToken = context.typedRequest<DiscoverPageLayoutRequest>()!!
            .featuredProductToken
            ?.toToken<TokenType.PRODUCT>()
            ?: return null

        val similarProducts = similarProductsFromCountrySearcher.getSimilarProductsFromCountry(
            currentProductToken = featuredProductToken.id,
            country = userSessionLocationProvider.getOrDefault().country ?: Country.USA,
        )

        // We want to display the original featured product in the first position
        val products = (listOf(featuredProductToken) + similarProducts).take(FEATURED_PRODUCTS_MAX_PRODUCTS)

        val platformId = actionScopedRequestInformation.getOrThrow().platformId
        val onClickEventName = "${platformId}_featured_products"

        return layoutElement.copy(
            onClickEventName = onClickEventName,
            tokens = products.map { it.id },
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(onClickEventName),
            ),
        )
    }
}
