package com.faire.layout.homepage.logged_out

import com.faire.category.CategoryPathIdentifiers
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.layout.OnClickEventNames
import com.faire.layout.homepage.logged_out.LoggedOutHomepageProductsCarouselType.GEO
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.LOGGED_OUT_HOMEPAGE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val CAROUSEL_MIN_PRODUCTS = 6
private val ORDERED_TOP_CATEGORY_PATHS = listOf(
    CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER,
    CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER,
    CategoryPathIdentifiers.PAPER_NOVELTY_PATH_IDENTIFIER,
    CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER,
    CategoryPathIdentifiers.BEAUTY_PATH_IDENTIFIER,
    CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER,
    CategoryPathIdentifiers.KIDS_BABY_PATH_IDENTIFIER,
    CategoryPathIdentifiers.JEWELRY_PATH_IDENTIFIER,
    CategoryPathIdentifiers.PET_PATH_IDENTIFIER,
    CategoryPathIdentifiers.FOOTWEAR_PATH_IDENTIFIER,
)

@Singleton
@TagProductArea(ProductArea.SEO)
class LoggedOutHomepageGeoProductsRecommender @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    private val topSellingHomepageProductImageDynamoProvider: TopSellingHomepageProductImageDynamoProvider,
) : GlobalLayoutRecommender() {

    override val config = RecommenderConfig(
        minTileOverride = CAROUSEL_MIN_PRODUCTS,
        shuffleTokens = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = PRODUCT_TILE_CAROUSEL,
                onClickEventName = OnClickEventNames.LOGGED_OUT_HOMEPAGE_GEO_PRODUCTS_CAROUSEL,
                displayPage = LOGGED_OUT_HOMEPAGE,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.LOGGED_OUT_HOME_GEO_PRODUCTS_CAROUSEL,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val userLocation = userSessionLocationProvider.getOrDefault()
        if (LoggedOutHomepageProductsCarouselEligibilityResolver.resolveCarouselType(userLocation) != GEO) {
            return null
        }

        // Collect all products for each category in geo-specificity order
        val categoryProductLists = mutableListOf<List<String>>()

        for (categoryPathIdentifier in ORDERED_TOP_CATEGORY_PATHS) {
            val geoPathIdentifiers = GeoPathIdentifierResolver
                .getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)
            val topSellingProductsMap = topSellingHomepageProductImageDynamoProvider.query(geoPathIdentifiers)
            val productTokens = mutableListOf<String>()

            for (geoPathIdentifier in geoPathIdentifiers) {
                val topSellingProducts = topSellingProductsMap[geoPathIdentifier]
                if (topSellingProducts == null || topSellingProducts.isEmpty()) {
                    continue
                }
                productTokens.addAll(topSellingProducts.map { it.productToken })
            }

            if (productTokens.isNotEmpty()) {
                categoryProductLists.add(productTokens.distinct())
            }
        }

        // Interleave products: 1 from each category in order, ensuring uniqueness during interleaving
        val productTokens = mutableListOf<String>()
        val seenProducts = mutableSetOf<String>()
        val categoryIndices = IntArray(categoryProductLists.size) { 0 }

        var hasMoreProducts = true
        while (hasMoreProducts) {
            hasMoreProducts = false

            for (categoryIndex in categoryProductLists.indices) {
                val categoryProducts = categoryProductLists[categoryIndex]
                var currentIndex = categoryIndices[categoryIndex]

                while (currentIndex < categoryProducts.size) {
                    val productToken = categoryProducts[currentIndex]
                    if (!seenProducts.contains(productToken)) {
                        productTokens.add(productToken)
                        seenProducts.add(productToken)
                        categoryIndices[categoryIndex] = currentIndex + 1
                        hasMoreProducts = true
                        break
                    }
                    currentIndex++
                }

                if (currentIndex >= categoryProducts.size) {
                    categoryIndices[categoryIndex] = currentIndex
                } else {
                    hasMoreProducts = true
                }
            }
        }

        if (productTokens.isEmpty()) {
            return null
        }

        return layoutElement.copy(
            mainText = layoutElementTranslator.get("layout.logged_out_homepage_geo_specific_products.title"),
            tokens = productTokens,
        )
    }
}
