package com.faire.layout.apparel.preorders

import com.faire.brand.BrandProductCountService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.SessionDataProvider
import com.faire.events.EventRecorder
import com.faire.layout.persistence.PreorderDateCount
import com.faire.localization.LocaleAgnosticCacheKey
import com.faire.preorder.apparel.SeasonYearFactory
import com.faire.preorder.apparel.SeasonYearPair
import com.faire.preorder.apparel.compareTo
import com.faire.preorder.brand.ApparelPreorderableBrandUtils
import com.faire.product.PreorderSeasonCalculator
import com.faire.proto.data.SeasonYear
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

/**
 * Recommendations logic used by the product page preorder carousel and grid
 */
@Singleton
internal class RealApparelPreorderSeasonRecommender @Inject internal constructor(
    private val dataLoader: ApparelPreorderSeasonRecommender.DataLoader,
    private val apparelPreorderableBrandUtils: ApparelPreorderableBrandUtils,
    private val apparelPreorderableProductUtils: ApparelPreorderableProductUtils,
    private val preorderSeasonCalculator: PreorderSeasonCalculator,
    private val seasonYearFactory: SeasonYearFactory,
    private val sessionDataProvider: SessionDataProvider,
    private val eventRecorder: EventRecorder,
    private val brandProductCountService: BrandProductCountService,
    caffeineProvider: CaffeineProvider,
) : ApparelPreorderSeasonRecommender {
    private data class CacheKey(
        val brandToken: Token<BRAND>,
        val minProducts: Int,
    ) : LocaleAgnosticCacheKey

    private val brandFeaturedCombinedSeasonCache = caffeineProvider
        .getWithRedisCaching<CacheKey, SeasonYearIdentifierAndProductCount>(
            expireAfter = Duration.ofHours(12),
            cacheName = "ApparelPreorderSeasonRecommender.brandFeaturedCombinedSeasonCache",
            valueTypeLiteral = object : TypeLiteral<SeasonYearIdentifierAndProductCount>() {},
            batchLoadFunction = CaffeineProvider.toBatchFunction { loadFeaturedPreorderCombinedSeason(it) },
            maximumSize = 2_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.APPAREL_BRAND,
        )

    override fun getLatestPreorderSeasonAndProducts(
        brandToken: Token<BRAND>,
        numProducts: Int,
        minProducts: Int,
        excludeProductToken: Token<PRODUCT>?,
    ): Pair<SeasonYearIdentifierAndProductCount, List<Token<PRODUCT>>>? {
        if (!apparelPreorderableBrandUtils.canViewApparelPreorderableBrand(brandToken)) return null

        val seasonYearIdAndProductCount = getFeaturedPreorderSeason(brandToken, minProducts) ?: return null
        val seasonYear = seasonYearFactory.create(seasonYearIdAndProductCount.seasonYearIdentifier)

        val productTokens = getProducts(
            brandToken,
            seasonYear,
            numProducts,
            minProducts,
            excludeProductToken,
        ) ?: return null

        return Pair(seasonYearIdAndProductCount, productTokens)
    }

    override fun fetchPreordersProductsForBrandBySeason(
        brandToken: Token<BRAND>,
        start: DateTime,
        end: DateTime,
        maxResults: Int,
        excludeProductToken: Token<PRODUCT>?,
    ): List<Token<PRODUCT>> {
        val apparelTaxonomyTypeTokens = apparelPreorderableProductUtils.getApparelTaxonomyTypeTokens()
        return dataLoader.getProductsForBrandBySeason(
            brandToken = brandToken,
            start = start,
            end = end,
            maxResults = maxResults,
            apparelTaxonomyTypeTokens = apparelTaxonomyTypeTokens,
            excludeProductToken = excludeProductToken,
        )
    }

    // Get the latest preorder season represented among preorderable products uploaded after `createdAfter`
    // that has enough products
    private fun getFeaturedPreorderSeason(
        brandToken: Token<BRAND>,
        minProducts: Int,
    ): SeasonYearIdentifierAndProductCount? {
        val seasonYearIdAndCount = brandFeaturedCombinedSeasonCache[CacheKey(brandToken, minProducts)]
        return if (seasonYearIdAndCount?.seasonYearIdentifier.isNullOrEmpty()) null else seasonYearIdAndCount
    }

    private fun loadFeaturedPreorderCombinedSeason(
        cacheKey: CacheKey,
    ): SeasonYearIdentifierAndProductCount {
        val brandToken = cacheKey.brandToken
        val minProducts = cacheKey.minProducts
        val preorderDateCounts = getPreorderDateCountsForBrand(brandToken)

        val productsPerSeasonPair = mutableMapOf<SeasonYearPair, Int>()
        for (row in preorderDateCounts) {
            val seasons = ShippingWindow.from(row.expectedShipDate, row.expectedShipWindowDays)
                ?.let { preorderSeasonCalculator.getSeasons(it) }
                ?.toList()
                ?: continue

            for (seasonPair in preorderSeasonCalculator.mergeSeasonYearsIntoCombinedSeasons(seasons)) {
                productsPerSeasonPair[seasonPair] = productsPerSeasonPair.getOrElse(seasonPair) { 0 } +
                    row.productCount.toInt()
            }
        }

        val sortedProductsPerSeasonPair = productsPerSeasonPair.toSortedMap(SeasonYearPair::compareTo)
        // Return the latest season that has enough products
        val featuredSeasonPair = sortedProductsPerSeasonPair.filterValues { it >= minProducts }
            .keys
            .lastOrNull()

        if (sortedProductsPerSeasonPair.isNotEmpty()
            && featuredSeasonPair != sortedProductsPerSeasonPair.keys.last()
        ) {
            eventRecorder.recordEndpoint(
                sessionData = sessionDataProvider.get(),
                path = "/older-preorder-season-for-evergreen-season-${brandToken.id}",
            )
        }

        return if (featuredSeasonPair != null) {
            val seasonApparelProductCount = brandProductCountService.getBrandProductCountForApparelPreorderSeasonYear(
                brandToken = brandToken,
                seasonYear = featuredSeasonPair.firstSeasonYear,
            )
            SeasonYearIdentifierAndProductCount(featuredSeasonPair.identifier!!, seasonApparelProductCount)
        } else {
            SeasonYearIdentifierAndProductCount("", 0L)
        }
    }

    private fun getPreorderDateCountsForBrand(brandToken: Token<BRAND>): List<PreorderDateCount> {
        val apparelTaxonomyTypeTokens = apparelPreorderableProductUtils.getApparelTaxonomyTypeTokens()
        return dataLoader.getPreorderDateCountsForBrand(brandToken, apparelTaxonomyTypeTokens)
    }

    private fun getProducts(
        brandToken: Token<BRAND>,
        seasonYear: SeasonYear,
        numProducts: Int,
        minProducts: Int,
        excludeProductToken: Token<PRODUCT>? = null,
    ): List<Token<PRODUCT>>? {
        val seasonPair = seasonYearFactory.mapSeasonYearToCombinedPair(seasonYear)
        val shipWindow = Pair(
            preorderSeasonCalculator.getSeasonAsWindow(seasonPair.firstSeasonYear),
            preorderSeasonCalculator.getSeasonAsWindow(seasonPair.secondSeasonYear),
        )

        val productTokens = fetchPreordersProductsForBrandBySeason(
            brandToken = brandToken,
            start = shipWindow.first.start,
            end = shipWindow.second.end, // season pairs are adjacent seasons, no discontinuity
            maxResults = numProducts,
            excludeProductToken = excludeProductToken,
        )

        if (productTokens.size < minProducts) return null

        return productTokens
    }
}
