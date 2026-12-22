package com.faire.layout.product_page

import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryTree
import com.faire.category.navigation.EcoFriendlyNavigation
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.containsAnyOf
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX
import com.faire.layout.product.ProductTreeNodesFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.fetcher.SimilarEcoFriendlyProductFetcher
import com.faire.recommendations.recommenders.product.ranker_applier.ProductScoreRankerApplier
import com.faire.taxonomy.EcoFriendlyAttributeCache
import com.faire.taxonomy.ProductAttributeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SOURCE_NAME = "product-page-similar-c2-eco-friendly-products-recommender"
private const val MAX_PRODUCTS = 20
private const val C2_TREE_LEVEL = 2

/**
 * Resolves the product-page "eco-friendly products you may like" carousel for
 * [ProductPageEcoFriendlySduiProducerRecommender]: eligibility, fetching, ranking and the CTA link.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageEcoFriendlyRecommendationService @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val transactor: Transactor,
    private val ecoFriendlyAttributeCache: EcoFriendlyAttributeCache,
    private val ecoFriendlyNavigation: EcoFriendlyNavigation,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationTreeService: NavigationTreeService,
    private val similarEcoFriendlyProductFetcherFactory: SimilarEcoFriendlyProductFetcher.Factory,
    private val productScoreRankerApplierFactory: ProductScoreRankerApplier.Factory,
    private val productTreeNodesFetcher: ProductTreeNodesFetcher,
    private val productAttributeFetcher: ProductAttributeFetcher,
) {
    /**
     * Ranked eco-friendly products related to the current product (which is never included), capped at
     * the carousel size, the platform-prefixed click event name, and the link to the matching
     * eco-friendly C2 category page.
     */
    data class Carousel(
        val productTokens: List<Token<PRODUCT>>,
        val onClickEventName: String,
        val ctaLink: String,
    )

    /**
     * Returns null when eco-friendly navigation is off for the retailer, when the current product carries
     * no eco-friendly attribute values, or when no related eco-friendly products can be found.
     * [platformId] is the request platform id (e.g. "web", "ios") so the legacy and modern recommenders
     * emit the same click event name.
     */
    fun resolveCarousel(retailerToken: Token<RETAILER>, productToken: Token<PRODUCT>, platformId: String): Carousel? {
        if (!ecoFriendlyNavigation.isEcoFriendlyNavigationEnabled(retailerToken)) return null
        if (!isEligibleProduct(productToken)) return null

        val categoryTree = navigationTreeService.getTree(retailerToken)
        val ecoCategoryPath = findEcoFriendlyCategoryPath(productToken, categoryTree) ?: return null
        val relatedC2 = ecoCategoryPath.firstOrNull { it.treeLevel == C2_TREE_LEVEL } ?: return null
        val categoryPathIdentifier = relatedC2.pathIdentifier ?: return null

        val productTokens = fetchRankedProducts(retailerToken, categoryPathIdentifier)
            .filter { it != productToken }
            .take(MAX_PRODUCTS)
        if (productTokens.isEmpty()) return null

        return Carousel(
            productTokens = productTokens,
            onClickEventName = "$platformId$ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX",
            ctaLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                .getCategoryPageUrl(ecoCategoryPath.mapNotNull { it.urlId })
                .toString(),
        )
    }

    private fun isEligibleProduct(productToken: Token<PRODUCT>): Boolean {
        val ecoFriendlyValueSlugs = ecoFriendlyAttributeCache
            .getAttributeAndValueData(LocaleKey.ENGLISH)
            .flatMap { it.attributeValues.map { v -> v.slug } }
            .toSet()
        if (ecoFriendlyValueSlugs.isEmpty()) return false

        val productValueSlugs = productAttributeFetcher
            .getAttributeSlugPairsForTokens(setOf(productToken))[productToken]
            .orEmpty()
            .mapToSet { it.second }
        return productValueSlugs.containsAnyOf(ecoFriendlyValueSlugs)
    }

    private fun findEcoFriendlyCategoryPath(productToken: Token<PRODUCT>, categoryTree: CategoryTree): List<Category>? {
        val productRelatedTreeNodes = transactor.callReplicaReadOnly {
            productTreeNodesFetcher.fetchTreeNodePathIdentifiers(
                productToken = productToken,
                treeLevel = C2_TREE_LEVEL,
            )
        }.sorted() // Sort to ensure consistent ordering across monolith and layout service
        return productRelatedTreeNodes.asSequence()
            .map { categoryTree.findPathCategoriesByPathIdentifier("$it|$ECO_FRIENDLY_PRODUCTS") }
            .firstOrNull { it.isNotEmpty() }
    }

    private fun fetchRankedProducts(retailerToken: Token<RETAILER>, categoryPathIdentifier: String): List<Token<PRODUCT>> {
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return listOf()
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        return genericProductTokenRecommenderFactory.create(recommenderRetailer, SOURCE_NAME)
            .getFromDataSources(
                listOf(
                    similarEcoFriendlyProductFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = SimilarEcoFriendlyProductFetcher.SimilarEcoFriendlyProductFetcherData(
                            categoryPathIdentifier = categoryPathIdentifier,
                        ),
                    ),
                ),
            )
            .rankWith(
                productScoreRankerApplierFactory.create(
                    audience = Unit,
                    data = ProductScoreRankerApplier.ProductScoreRankerApplierData(maxProductsToTake = MAX_PRODUCTS * 3),
                ),
            )
            .takeResults(maxResult = MAX_PRODUCTS * 3)
            .orEmpty()
    }

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-eco-friendly.title"
    }
}
