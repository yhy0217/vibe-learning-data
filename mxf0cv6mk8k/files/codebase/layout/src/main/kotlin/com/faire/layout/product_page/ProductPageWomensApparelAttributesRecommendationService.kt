package com.faire.layout.product_page

import com.faire.category.CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_PATH_IDENTIFIER
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getUniqueDisplayName
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ApparelAttributeRankingProvider
import com.faire.layout.OnClickEventNames.PDP_SHOP_BY_ATTRIBUTES
import com.faire.layout.migrating.ProductCarouselFetcher
import com.faire.layout.product.ProductTreeNodesFetcher
import com.faire.localization.StringTranslator
import com.faire.product.ApparelAttributeSlugs.SEASON
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.search.filters.SearchFilterKeys.PRODUCT_ATTRIBUTE_KEY_PREFIX
import com.faire.taxonomy.CategoryAttributeCache
import com.faire.taxonomy.ProductAttributeFetcher
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NUM_PRODUCTS_SHOP_BY_CAROUSEL = 10
private const val C3_TREE_LEVEL = 3
private const val CAROUSEL_TITLE_STRING_KEY = "pdp_page.attribute_based_product_carousel.title"
private const val CTA_TEXT_STRING_KEY = "categories.shop"

/**
 * Resolves the product-page "More {attribute} styles" shop-by-attribute carousel for women's apparel
 * products for [ProductPageWomensApparelAttributesSduiProducerRecommender]: the category and attribute
 * lookup, the per-attribute search, and the copy.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageWomensApparelAttributesRecommendationService @Inject constructor(
    private val productCarouselFetcherProvider: Provider<ProductCarouselFetcher>,
    private val sessionDataProvider: SessionDataProvider,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val productAttributeFetcher: ProductAttributeFetcher,
    private val productTreeNodesFetcher: ProductTreeNodesFetcher,
    private val categoryAttributeCache: CategoryAttributeCache,
    private val navigationTreeService: NavigationTreeService,
) {
    /**
     * The highest-ranked product attribute with enough matching products in the product's women's
     * apparel C3, rendered as copy and a category-page link filtered to that attribute. [ctaText] is
     * null on the mobile app, which renders an arrow instead; [ctaLink] is absolute on the mobile app
     * and a site-relative path on web.
     */
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val ctaText: String?,
        val ctaLink: String,
        val productTokens: List<Token<PRODUCT>>,
    )

    /**
     * Returns null when the session has no user locale, when the product is not in a women's apparel
     * C3, when none of its ranked attributes has [NUM_PRODUCTS_SHOP_BY_CAROUSEL] other products, or
     * when the category path or attribute translation is incomplete. [platformId] is the request
     * platform id (e.g. "web", "ios") so the legacy and modern recommenders emit the same click event
     * name.
     */
    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        platformId: String,
        isMobileApp: Boolean,
    ): Carousel? {
        val localeKey = sessionDataProvider.get()?.userLocaleKey ?: return null
        val categoryTree = navigationTreeService.getTree(retailerToken)

        val productRelatedPathIds = productTreeNodesFetcher.fetchTreeNodePathIdentifiers(productToken, C3_TREE_LEVEL)
            .sorted()
            .filter { pathIdentifier ->
                pathIdentifier.startsWith(APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER) ||
                    pathIdentifier.startsWith(WOMEN_APPAREL_PATH_IDENTIFIER)
            }
        val category = productRelatedPathIds.firstNotNullOfOrNull { categoryTree.findCategoryByPathIdentifier(it) }
            ?: return null
        val pathIdentifier = category.pathIdentifier ?: return null

        val categoryAttributeData = categoryAttributeCache.getAttributeSlugData(
            categoryPathIdentifiers = listOf(pathIdentifier),
            localeKey = localeKey,
        )
        val sortedAttributes = productAttributeFetcher
            .getAttributeSlugPairsForTokens(setOf(productToken))[productToken]
            .orEmpty()
            .filterNot { it.first == SEASON || ApparelAttributeRankingProvider.getRanking(it.first, it.second) == null }
            .sortedByDescending { ApparelAttributeRankingProvider.getRanking(it.first, it.second) }

        val (attribute, productTokens) = retrieveProductsFromAttributes(
            sortedAttributes = sortedAttributes,
            pathIdentifier = pathIdentifier,
            retailerToken = retailerToken,
            productToken = productToken,
        ) ?: return null

        val c2Category = categoryTree.findParentCategory(category) ?: return null
        val c1Category = categoryTree.findParentCategory(c2Category) ?: return null
        val url = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).scrollToResultsCategoryPage(
            categories = listOf(c1Category, c2Category, category),
            filterKeys = listOf(attributeFilterKey(attribute)),
            scrollToResults = false,
        )
        val translatedAttribute = categoryAttributeData.attributeValuesSlugToTranslations[attribute.second]
            ?: return null

        return Carousel(
            mainText = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY, translatedAttribute.lowercase()),
            onClickEventName = "$platformId$PDP_SHOP_BY_ATTRIBUTES",
            ctaText = if (isMobileApp) {
                null
            } else {
                stringTranslator.get(CTA_TEXT_STRING_KEY, category.getUniqueDisplayName())
            },
            ctaLink = if (isMobileApp) url.toString() else "${url?.encodedPath}?${url?.encodedQuery}",
            productTokens = productTokens,
        )
    }

    private fun retrieveProductsFromAttributes(
        sortedAttributes: List<Pair<Slug<TaxonomyAttribute>, Slug<TaxonomyAttributeValue>>>,
        pathIdentifier: String,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
    ): Pair<Pair<Slug<TaxonomyAttribute>, Slug<TaxonomyAttributeValue>>, List<Token<PRODUCT>>>? {
        for (attribute in sortedAttributes) {
            val productTokens = productCarouselFetcherProvider.get().catnavSearchProductTokens(
                pathIdentifier = pathIdentifier,
                filterKeys = listOf(attributeFilterKey(attribute)),
                retailerToken = retailerToken.id,
            ).filterNot { it == productToken }

            if (productTokens.size >= NUM_PRODUCTS_SHOP_BY_CAROUSEL) {
                return Pair(attribute, productTokens.take(NUM_PRODUCTS_SHOP_BY_CAROUSEL))
            }
        }
        return null
    }

    private fun attributeFilterKey(
        attribute: Pair<Slug<TaxonomyAttribute>, Slug<TaxonomyAttributeValue>>,
    ): String = "$PRODUCT_ATTRIBUTE_KEY_PREFIX${attribute.first}:${attribute.second}"
}
