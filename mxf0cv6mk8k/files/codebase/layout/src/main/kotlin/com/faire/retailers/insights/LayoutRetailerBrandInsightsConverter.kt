package com.faire.retailers.insights

import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.brand.promos.fromLayoutRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.fromJson
import com.faire.common.mapToSet
import com.faire.common.sortedByOrderIn
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.getHighestTier
import com.faire.core.session.RequestInformation
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.ProductBasedCollectionQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.persistence.Transactor
import com.faire.product.ProductRecommendationHelper
import com.faire.product_restrictions.removeRestrictedProducts
import com.faire.product_restrictions.toRestrictedProductBrand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Sizing
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.BACK_IN_STOCK
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.INSIGHT_TYPE_UNKNOWN
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCTS
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PROMOTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_TO_FAIRE_SOURCE
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.ZIPCODE_PROTECTION_EXPIRING
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateCardInformation
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateInformation
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.restricted_products.RestrictedProductContext
import com.faire.restricted_products.RestrictedProductRule
import com.faire.retailers.insights.RetailerBrandInsightContent.BackInStockContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductBasedCollectionContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewPromotionContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewToFaireSourceContent
import com.faire.scope.LegacyRenderingConfig
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val MARKET_ICON = FaireIcon(
    type = FaireIcon.Type.FAIRE_SUMMER_MARKET,
    iconSize = Sizing.SIZING_S,
    colorToken = ColorTokenKey.CORE_BADGE_ICON_MARKET,
)
private const val MAX_PRODUCTS_TO_RANK = 30
private const val MAX_PRODUCT_TILES_PER_INSIGHT = 4

@Singleton
internal class LayoutRetailerBrandInsightsConverter @Inject constructor(
    private val brandPromoDescriptions: BrandPromoDescriptions,
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val gson: Gson,
    private val layoutRetailerBrandInsightFormatter: LayoutRetailerBrandInsightFormatter,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val promotionalEventCatalogBrandPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val restrictedProductRuleFactory: RestrictedProductRule.Factory<*>,
    private val recommendableBrandsFilter: RecommendableBrandsFilter,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun convertInsightToBrandUpdatesInformation(
        brandUpdateInsightData: List<BrandUpdateInsightData>,
        retailerToken: Token<RETAILER>,
        requestId: String,
    ): List<BrandUpdateInformation> {
        val filteredInsightData = filterInsightsByExperimentFlags(brandUpdateInsightData, retailerToken)
        val enrichmentResultsByInsight = getEnrichmentResultByInsights(
            filteredInsightData,
            retailerToken,
            requestId,
        )
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false
        val marketStatusByBrand = getMarketInformation(filteredInsightData, retailerToken)

        return filteredInsightData.mapNotNull { insightInfo ->
            val brandData = insightInfo.brandUpdateBrandData
            val enrichmentResults = enrichmentResultsByInsight.getValue(insightInfo)
            if (enrichmentResults.enrichedProductTiles.isEmpty()) return@mapNotNull null
            BrandUpdateInformation(
                productTiles = enrichmentResults.enrichedProductTiles,
                cardInformation = BrandUpdateCardInformation(
                    title = brandData.brandName,
                    subtitle = layoutRetailerBrandInsightFormatter.getSubtitle(
                        type = insightInfo.type,
                        content = insightInfo.content,
                        retailerToken = retailerToken,
                        productCount = enrichmentResults.numberOfProducts,
                        brandToken = brandData.brandToken,
                    ),
                    subTitleColor = layoutRetailerBrandInsightFormatter.getSubtitleColor(type = insightInfo.type),
                    cta = layoutRetailerBrandInsightFormatter.getCtaLink(
                        type = insightInfo.type,
                        brandToken = brandData.brandToken,
                        content = insightInfo.content,
                        isMobileApp = isMobileApp,
                    ),
                    brandProfileImage = brandData.brandProfileImage,
                    insiderLabel = enrichmentResults.insightLabel,
                    faireSourceLabel = enrichmentResults.faireSourceLabel,
                    date = layoutRetailerBrandInsightFormatter.getFormattedTimeSince(insightInfo.availableAt),
                    marketInformation = marketStatusByBrand[brandData.brandToken],
                    marketIcon = if (marketStatusByBrand[brandData.brandToken] != null) {
                        MARKET_ICON
                    } else {
                        null
                    },
                ),
                brandToken = brandData.brandToken.id,
                insightTokens = insightInfo.insightTokens.map { it.id },
                isFirstSeenInsight = insightInfo.isFirstSeenInsight,
                isInsightSeen = insightInfo.isInsightSeen,
                insightTypeString = insightInfo.type.name,
            )
        }
    }

    internal fun shouldShowNewToFaireSource(retailerToken: Token<RETAILER>): Boolean {
        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
    }

    private fun filterInsightsByExperimentFlags(
        brandUpdateInsightData: List<BrandUpdateInsightData>,
        retailerToken: Token<RETAILER>,
    ): List<BrandUpdateInsightData> {
        val showNewToFaireSource = shouldShowNewToFaireSource(retailerToken)

        return brandUpdateInsightData.filter { insightData ->
            if (insightData.type == NEW_TO_FAIRE_SOURCE) {
                showNewToFaireSource
            } else {
                true
            }
        }
    }

    private fun extractProductTokensFromInsight(
        type: RetailerBrandInsight.InsightType,
        content: String,
    ): Set<Token<PRODUCT>> {
        return when (type) {
            INSIGHT_TYPE_UNKNOWN,
            ZIPCODE_PROTECTION_EXPIRING,
            -> setOf()
            NEW_TO_FAIRE_SOURCE -> {
                val newToFaireSourceContent = gson.fromJson<NewToFaireSourceContent>(content)
                transactor.callReplicaReadOnly { session ->
                    ProductsQueries.findRecentPublishedBrandProductTokens(
                        session = session,
                        brandToken = newToFaireSourceContent.brandToken,
                        maxResult = MAX_PRODUCTS_TO_RANK,
                    ).toSet()
                }
            }
            NEW_PRODUCTS -> gson.fromJson<NewProductsContent>(content).productTokens.take(MAX_PRODUCTS_TO_RANK).toSet()
            NEW_PROMOTION -> {
                val newPromotionContent = gson.fromJson<NewPromotionContent>(content)
                val brandPromoCollection = wireCache.getBrandPromoCollectionByTokens(
                    listOf(newPromotionContent.brandPromoCollectionToken),
                )[newPromotionContent.brandPromoCollectionToken] ?: return setOf()
                val productsWithPromotion = brandPromoCollection.promos.asSequence()
                    .mapNotNull { it.productToken?.toToken<PRODUCT>() }
                    .take(MAX_PRODUCTS_TO_RANK)
                    .toSet()
                productsWithPromotion.ifEmpty {
                    transactor.callReplicaReadOnly { session ->
                        ProductsQueries.findRecentPublishedBrandProductTokens(
                            session = session,
                            brandToken = brandPromoCollection.brandToken!!.toToken(),
                            maxResult = MAX_PRODUCTS_TO_RANK,
                        ).toSet()
                    }
                }
            }
            BACK_IN_STOCK -> setOf(gson.fromJson<BackInStockContent>(content).productToken)
            NEW_PRODUCT_BASED_COLLECTION -> {
                val parsedContent = gson.fromJson<NewProductBasedCollectionContent>(content)
                transactor.callReplicaReadOnly { session ->
                    ProductBasedCollectionQueries.getProductsByCollectionToken(
                        session = session,
                        token = parsedContent.productBasedCollectionToken,
                        maxResults = MAX_PRODUCTS_TO_RANK,
                    )
                }.toSet()
            }
        }
    }

    private fun getEnrichmentResultByInsights(
        brandUpdateInsightData: List<BrandUpdateInsightData>,
        retailerToken: Token<RETAILER>,
        requestId: String,
    ): Map<BrandUpdateInsightData, EnrichmentResults> {
        val maxProductsPerInsight = MAX_PRODUCT_TILES_PER_INSIGHT
        val retailer = wireCache.getRetailer(retailerToken)!!
        val insightToProductTokens = brandUpdateInsightData.associateWith {
            extractProductTokensFromInsight(it.type, it.content)
        }

        // Filter products based on retailer eligibility using RestrictedProductRule
        val filteredInsightToProductTokens = filterProductsForRetailerEligibility(
            retailerToken = retailerToken,
            insightToProductTokens = insightToProductTokens,
            brandUpdateInsightData = brandUpdateInsightData,
        )

        val allProductTokens = filteredInsightToProductTokens.values.flatten().map { it.id }

        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        val sortedProductTokens = productRecommendationHelper.rankProductsInRealTime(
            productTokens = allProductTokens,
            retailerToken = retailerToken,
            retailer = recommenderRetailer,
            requestId = requestId,
            sourceName = javaClass.simpleName,
            minProducts = 0,
            maxProducts = allProductTokens.size,
            categoryPathIdentifier = null,
        ).map { it.toToken<PRODUCT>() }

        val limitedProductTokensByInsight = filteredInsightToProductTokens.mapValues { (_, productTokens) ->
            productTokens.sortedByOrderIn(sortedProductTokens)
                .take(maxProductsPerInsight)
        }

        val productTokensToEnrich = limitedProductTokensByInsight.values.flatten()
        val leanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTilesFromTokens(
            productTokens = productTokensToEnrich,
            renderingConfig = LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        val insiderLabelsByBrand = leanProductTilesWithBrands.brands.values.associate { it.token to it.insiderLabel }
        val faireSourceLabelsByBrand = leanProductTilesWithBrands.brands.values.associate { it.token to it.faireSourceLabel }

        val enrichedTileByToken = leanProductTilesWithBrands.products.values.flatten()
            .associateBy { it.product!!.token!!.toToken<PRODUCT>() }
        return limitedProductTokensByInsight.mapValues { (key, productTokens) ->
            val brandTokenId = key.brandUpdateBrandData.brandToken.id
            val insiderLabel = insiderLabelsByBrand[brandTokenId]
            val faireSourceLabel = faireSourceLabelsByBrand[brandTokenId]
            EnrichmentResults(
                insightLabel = insiderLabel,
                faireSourceLabel = faireSourceLabel,
                enrichedProductTiles = productTokens.mapNotNull { productToken ->
                    enrichedTileByToken[productToken]
                },
                // Use original count from filtered insights for accurate count
                numberOfProducts = filteredInsightToProductTokens[key]?.size ?: 0,
            )
        }
    }

    /**
     * Filters products based on retailer eligibility using RestrictedProductRule system.
     * This includes filtering for alcohol restrictions, preorder eligibility, geographic restrictions, etc.
     */
    private fun filterProductsForRetailerEligibility(
        retailerToken: Token<RETAILER>,
        insightToProductTokens: Map<BrandUpdateInsightData, Set<Token<PRODUCT>>>,
        brandUpdateInsightData: List<BrandUpdateInsightData>,
    ): Map<BrandUpdateInsightData, Set<Token<PRODUCT>>> {
        if (insightToProductTokens.isEmpty()) return insightToProductTokens

        val allProductTokens = insightToProductTokens.values.flatten().toSet()
        val brandTokens = brandUpdateInsightData.mapToSet { it.brandUpdateBrandData.brandToken }

        // Apply brand exclusion rules to filter out products from excluded brands
        val allowedBrands = recommendableBrandsFilter.filter(brandTokens, maxResults = null, includeBadScores = true)
        val products: Map<Token<PRODUCT>, LayoutProduct> = wireCache.getProductsByTokens(allProductTokens)
        val productsAfterBrandFilters = products.values.filter { it.brandToken!!.toToken() in allowedBrands }

        val brands = wireCache.getBrandsByTokens(allowedBrands)
        val brandRestrictions = brands.mapValues { (_, brand) -> brand.toRestrictedProductBrand() }

        // Create product-to-brand mapping for the filtering
        val productBrandsByToken = productsAfterBrandFilters.associate { product ->
            product.token!! to brandRestrictions.getValue(product.brandToken!!.toToken())
        }

        // Create RestrictedProductContext for the retailer
        val retailer = wireCache.getRetailer(retailerToken)!!
        val context = RestrictedProductContext(
            retailerToken = retailerToken,
            brandToken = null,
            isAdmin = false,
            isEmployee = false,
            isRobotUser = false,
            isLoggedOutSession = false,
            isIdentityConfirmed = retailer.identityConfirmed == true,
            emailAddress = null,
            editingAsBrandToken = null,
        )

        // Create all the applicable rules for this retailer
        val restrictedProductRules = restrictedProductRuleFactory.create(context)

        val eligibleProductTokens = restrictedProductRules.removeRestrictedProducts(
            products = productsAfterBrandFilters,
            minNumberOfProductsInclusive = 0,
            identifierName = "insight products",
            productBrandsByToken = productBrandsByToken,
        ).mapToSet { it.token!!.toToken<PRODUCT>() }

        // Filter the original insight mappings to only include eligible products
        return insightToProductTokens.mapValues { (_, productTokens) ->
            productTokens.intersect(eligibleProductTokens)
        }
    }

    fun getBrandInsightsForRecommendation(
        brandUpdateInsightData: List<BrandUpdateInsightData>,
        retailerToken: Token<RETAILER>,
        requestId: String,
        enrichProductTiles: Boolean = true,
    ): List<BrandInsightRecommendationData> {
        val maxProductsPerInsight = MAX_PRODUCT_TILES_PER_INSIGHT
        val filteredInsightData = filterInsightsByExperimentFlags(brandUpdateInsightData, retailerToken)
        val retailer = wireCache.getRetailer(retailerToken)!!
        val insightToProductTokens = filteredInsightData.associateWith {
            extractProductTokensFromInsight(it.type, it.content)
        }
        val filteredInsightToProductTokens = filterProductsForRetailerEligibility(
            retailerToken = retailerToken,
            insightToProductTokens = insightToProductTokens,
            brandUpdateInsightData = filteredInsightData,
        )
        val allProductTokens = filteredInsightToProductTokens.values.flatten().map { it.id }
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        val sortedProductTokens = productRecommendationHelper.rankProductsInRealTime(
            productTokens = allProductTokens,
            retailerToken = retailerToken,
            retailer = recommenderRetailer,
            requestId = requestId,
            sourceName = javaClass.simpleName,
            minProducts = 0,
            maxProducts = allProductTokens.size,
            categoryPathIdentifier = null,
        ).map { it.toToken<PRODUCT>() }
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false
        val marketStatusByBrand = getMarketInformation(filteredInsightData, retailerToken)

        val limitedProductTokensByInsight = filteredInsightData.associateWith { insightInfo ->
            filteredInsightToProductTokens.getValue(insightInfo)
                .sortedByOrderIn(sortedProductTokens)
                .take(maxProductsPerInsight)
        }
        val allLimitedProductTokens = limitedProductTokensByInsight.values.flatten()
        val enrichedProductTiles = if (enrichProductTiles) {
            buildEnrichedProductTiles(allLimitedProductTokens)
        } else {
            EnrichedProductTilesResult(productTilesByToken = allLimitedProductTokens.associateWith { it.toStubLeanProductTile() })
        }

        return filteredInsightData.mapNotNull { insightInfo ->
            val brandData = insightInfo.brandUpdateBrandData
            val productTiles = limitedProductTokensByInsight.getValue(insightInfo)
                .mapNotNull { enrichedProductTiles.productTilesByToken[it] }
            if (productTiles.isEmpty()) return@mapNotNull null
            BrandInsightRecommendationData(
                brandToken = brandData.brandToken.id,
                productTiles = productTiles,
                totalProductCount = filteredInsightToProductTokens[insightInfo]?.size ?: 0,
                cardInformation = BrandUpdateCardInformation(
                    title = brandData.brandName,
                    subtitle = layoutRetailerBrandInsightFormatter.getSubtitle(
                        type = insightInfo.type,
                        content = insightInfo.content,
                        retailerToken = retailerToken,
                        productCount = filteredInsightToProductTokens[insightInfo]?.size ?: 0,
                        brandToken = brandData.brandToken,
                    ),
                    subTitleColor = layoutRetailerBrandInsightFormatter.getSubtitleColor(type = insightInfo.type),
                    cta = layoutRetailerBrandInsightFormatter.getCtaLink(
                        type = insightInfo.type,
                        brandToken = brandData.brandToken,
                        content = insightInfo.content,
                        isMobileApp = isMobileApp,
                    ),
                    brandProfileImage = brandData.brandProfileImage,
                    insiderLabel = enrichedProductTiles.insiderLabelsByBrand[brandData.brandToken.id],
                    faireSourceLabel = enrichedProductTiles.faireSourceLabelsByBrand[brandData.brandToken.id],
                    date = layoutRetailerBrandInsightFormatter.getFormattedTimeSince(insightInfo.availableAt),
                    marketInformation = marketStatusByBrand[brandData.brandToken],
                    marketIcon = if (marketStatusByBrand[brandData.brandToken] != null) MARKET_ICON else null,
                ),
                insightTokens = insightInfo.insightTokens.map { it.id },
                isFirstSeenInsight = insightInfo.isFirstSeenInsight,
                isInsightSeen = insightInfo.isInsightSeen,
                insightTypeString = insightInfo.type.name,
            )
        }
    }

    private fun Token<PRODUCT>.toStubLeanProductTile(): LeanProductTile =
        LeanProductTile(product = LeanProductTile.LeanProduct(token = id))

    private fun buildEnrichedProductTiles(productTokens: List<Token<PRODUCT>>): EnrichedProductTilesResult {
        if (productTokens.isEmpty()) return EnrichedProductTilesResult(productTilesByToken = mapOf())
        val leanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTilesFromTokens(
            productTokens = productTokens,
            renderingConfig = LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        return EnrichedProductTilesResult(
            productTilesByToken = leanProductTilesWithBrands.products[LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS].orEmpty()
                .associateBy { it.product!!.token!!.toToken<PRODUCT>() },
            insiderLabelsByBrand = leanProductTilesWithBrands.brands.values.associate { it.token to it.insiderLabel },
            faireSourceLabelsByBrand = leanProductTilesWithBrands.brands.values.associate { it.token to it.faireSourceLabel },
        )
    }

    private data class EnrichedProductTilesResult(
        val productTilesByToken: Map<Token<PRODUCT>, LeanProductTile>,
        val insiderLabelsByBrand: Map<String?, InsiderLabel?> = mapOf(),
        val faireSourceLabelsByBrand: Map<String?, InformationMessage?> = mapOf(),
    )

    data class BrandInsightRecommendationData(
        val brandToken: String,
        val productTiles: List<LeanProductTile>,
        val totalProductCount: Int,
        val cardInformation: BrandUpdateCardInformation,
        val insightTokens: List<String>,
        val isFirstSeenInsight: Boolean,
        val isInsightSeen: Boolean,
        val insightTypeString: String,
    )

    private fun getMarketInformation(
        brandUpdateInsightData: List<BrandUpdateInsightData>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, String?> {
        val activePromotionalEvent = if (nextOrActivePromotionalEventFetcher.isEventActive(retailerToken)) {
            nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent?.type
        } else {
            null
        }

        val retailer = wireCache.getRetailer(retailerToken)!!
        val brandPromoRetailer = BrandPromoDescriptions.BrandPromoDescriptionsRetailer.fromLayoutRetailer(retailer)

        val promosByBrands = activePromotionalEvent?.let {
            promotionalEventCatalogBrandPromoCollectionCache.getForBrands(
                brandUpdateInsightData.mapToSet { it.brandUpdateBrandData.brandToken },
                activePromotionalEvent,
            )
        } ?: mapOf()

        return promosByBrands.mapValues { (_, brandPromoCollection) ->
            val bestBrandPromo = brandPromoCollection.getHighestTier()
            brandPromoDescriptions.getDescription(
                retailer = brandPromoRetailer,
                brandPromos = listOf(bestBrandPromo),
                faireFundedPromo = null,
                hasInsiderFreeShipping = false,
                useProductSpecificContext = bestBrandPromo.type == BrandPromoCollection.Type.PRODUCT,
            )
        }
    }

    private data class EnrichmentResults(
        val insightLabel: InsiderLabel?,
        val faireSourceLabel: InformationMessage?,
        val enrichedProductTiles: List<LeanProductTile>,
        val numberOfProducts: Int,
    )
}
