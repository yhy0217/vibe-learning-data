package com.faire.retailers.insights

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.mapToSet
import com.faire.common.sortedByOrderIn
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.SessionToken
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.RetailerBrandInsightQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.InsightTile
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateInformation
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.GenericRecommenderConstants.MAX_RANKER_INPUT
import com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier
import com.faire.retailers.RetailerZipCodeProtector
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration
import kotlin.math.max

private const val MULTIPLIER_FOR_RELEVANCY_INSIGHTS = 50

@Singleton
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutRetailerBrandInsightsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
    private val retailerBrandInsightsConverter: LayoutRetailerBrandInsightsConverter,
    private val wireAdapter: WireAdapter,
    private val retailerBrandInsightsCondenser: RetailerBrandInsightsCondenser,
    private val genericBrandTokenRecommenderFactory: GenericRecommender.Factory<Token<BRAND>>,
    private val inferenceBrandRankerApplierFactory: InferenceBrandRankerApplier.Factory,
    private val wireCache: WireCache,
    private val sessionDataProvider: SessionDataProvider,
    private val paginationIdCodec: RetailerInsightPaginationIdCodec,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : RetailerBrandInsightsFetcher {
    private val brandsToIgnoreUnseenUpdatesFromCache =
        redisOnlyCacheProvider.getRedisCache<SessionToken, Set<Token<BRAND>>>(
            cacheName = "RealRetailerBrandInsightsFetcher.brandsToIgnoreUnseenUpdatesFromSession",
            expireMillis = Duration.ofMinutes(10).toMillis(),
            valueTypeLiteral = typeLiteral<Set<Token<BRAND>>>(),
            compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
            productArea = ProductArea.INSIGHTS_UPDATES_HUB,
        )

    private val brandsToIgnoreByPaginationCache =
        redisOnlyCacheProvider.getRedisSetCache<String, Token<BRAND>>(
            cacheName = "RetailerBrandInsightsFetcher.brandsToIgnoreByPaginationSet",
            expireDuration = Duration.ofMinutes(10),
            valueTypeLiteral = typeLiteral<Token<BRAND>>(),
        )

    override fun getRetailerBrandInsightTokens(
        retailerToken: Token<RETAILER>,
        insightTypes: Set<InsightType>?,
        limit: Int?,
        start: DateTime?,
        end: DateTime?,
    ): List<Token<RETAILER_BRAND_INSIGHT>> {
        TODO("Not yet implemented")
    }

    override fun getRecentRetailerBrandInsightsBrandTokens(
        retailerToken: Token<RETAILER>,
        insightTypes: Set<InsightType>?,
        brandsToIgnore: Map<Token<BRAND>, DateTime>,
        limit: Int,
        numInsightsToDropFromStart: Int,
    ): Map<Token<BRAND>, Set<Token<PRODUCT>>> {
        TODO("Not yet implemented")
    }

    override fun getPaginatedRetailerBrandInsightTiles(
        retailerToken: Token<RETAILER>,
        pageNumber: Int,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        truncateBrandNames: Boolean,
    ): QueryResultWithTotalCount<InsightTile> {
        TODO("Not yet implemented")
    }

    override fun getPaginatedRetailerBrandInsightTilesAndTypes(
        retailerToken: Token<RETAILER>,
        pageNumber: Int,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        truncateBrandNames: Boolean,
    ): QueryResultWithTotalCount<RetailerBrandInsightsFetcher.InsightTileAndTypePair> {
        TODO("Not yet implemented")
    }

    override fun getInsightTilesFromTokens(
        retailerToken: Token<RETAILER>,
        insightTokens: List<Token<RETAILER_BRAND_INSIGHT>>,
        truncateBrandName: Boolean,
        insightTypes: List<InsightType>?,
    ): List<InsightTile> {
        TODO("Not yet implemented")
    }

    override fun getRetailerBrandInsightCountsByType(
        retailerToken: Token<RETAILER>,
        insightTypes: Set<InsightType>?,
    ): Map<InsightType, Long> {
        TODO("Not yet implemented")
    }

    override fun getInsightBrandTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun getInsightTypeByToken(
        insightTokens: List<Token<RETAILER_BRAND_INSIGHT>>,
    ): Map<Token<RETAILER_BRAND_INSIGHT>, InsightType> {
        TODO("Not yet implemented")
    }

    override fun getInsightExpirationDateByToken(
        insightTokens: List<Token<RETAILER_BRAND_INSIGHT>>,
    ): Map<Token<RETAILER_BRAND_INSIGHT>, DateTime> {
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.findByTokens(session, insightTokens)
                .associateBy({ it.token }, { it.expiresAt })
        }
    }

    override fun getInsightsByCursor(
        cursor: String?,
        retailerToken: Token<RETAILER>,
        requestId: String,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        sortBy: BrandUpdatesSortBy?,
        useSessionIgnoreCache: Boolean,
        enrichProductTiles: Boolean,
        isFirstPageLoad: Boolean,
    ): Pair<List<BrandUpdateInformation>, String?> {
        val parsedCursor = RetailerInsightCursor.parseCursor(cursor, clock)
        // Use sortBy parameter if provided, otherwise fall back to cursor-based logic for backward compatibility
        val shouldUseRelevancy = sortBy?.let { it == BrandUpdatesSortBy.RELEVANCY }
            ?: !parsedCursor.isLastInsightSeen
        val effectiveCursor = if (shouldUseRelevancy && useSessionIgnoreCache) {
            parsedCursor.copy(
                paginationId = resolvePaginationId(
                    cursor = parsedCursor,
                    isFirstPageLoad = isFirstPageLoad,
                    requestId = requestId,
                ),
            )
        } else {
            parsedCursor
        }
        return if (shouldUseRelevancy) {
            fetchCursorBasedInsightsByRelevancy(
                cursor = effectiveCursor,
                retailerToken = retailerToken,
                requestId = requestId,
                pageSize = pageSize,
                insightTypes = insightTypes,
                useSessionIgnoreCache = useSessionIgnoreCache,
                enrichProductTiles = enrichProductTiles,
                isFirstPageLoad = isFirstPageLoad,
            )
        } else {
            fetchCursorBasedInsightsByRecency(
                cursor = effectiveCursor,
                retailerToken = retailerToken,
                requestId = requestId,
                pageSize = pageSize,
                insightTypes = insightTypes,
                enrichProductTiles = enrichProductTiles,
            )
        }
    }

    private fun fetchCursorBasedInsightsByRelevancy(
        cursor: RetailerInsightCursor,
        retailerToken: Token<RETAILER>,
        requestId: String,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        useSessionIgnoreCache: Boolean,
        enrichProductTiles: Boolean,
        isFirstPageLoad: Boolean,
    ): Pair<List<BrandUpdateInformation>, String?> {
        // 1. retrieve top brands with unseen updates where the brand hasn't been seen in a while
        // It's important that the brand itself hasn't been seen in a while for brands that have a lot of updates
        val brandsWithUnseenUpdates = getRelevantBrandsWithUnseenUpdates(
            // we need to know if there are additional brands with unseen insights
            pageSize = pageSize + 1,
            retailerToken = retailerToken,
            requestId = requestId,
            insightTypes = insightTypes,
            useSessionIgnoreCache = useSessionIgnoreCache,
            isFirstPageLoad = isFirstPageLoad,
            paginationId = cursor.paginationId,
        )

        // some large multiplier (this is fine since the number of brands is smaller)
        // we want to be able to aggressively combine new product insights
        val enlargedPageSize = pageSize * MULTIPLIER_FOR_RELEVANCY_INSIGHTS

        // 2. retrieve unseen insights from brands
        val insights = transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getRelevancyCursorPaginatedInsights(
                session = session,
                retailerToken = retailerToken,
                // combine similar insights
                batchSize = enlargedPageSize,
                brandTokensForUnseen = brandsWithUnseenUpdates.toSet(),
                now = clock.currentDateTime(),
                toBrandProfileImage = wireAdapter::toWire,
                insightTypes = insightTypes,
            )
        }

        // 3. condense all new products insights
        val condensedBrandInsightInformation = retailerBrandInsightsCondenser.collapseSimilarBrandUpdates(
            insights = insights,
            pageSize = enlargedPageSize,
        )

        val top2InsightsPerBrandUnbounded = retailerBrandInsightsCondenser
            .collapseToAtMostTwoUpdatesPerBrand(condensedBrandInsightInformation)
            .sortedByOrderIn(brandsWithUnseenUpdates) { it.brandUpdateBrandData.brandToken }

        val top2InsightsPerBrand = top2InsightsPerBrandUnbounded.take(pageSize)
        // this is why we fetched an extra brand above
        val nextPageIncludesUnseen = top2InsightsPerBrandUnbounded.size > pageSize

        // update list of brands that can't be shown to the retailer
        if (useSessionIgnoreCache) {
            addBrandsToIgnoreUnseenUpdatesFrom(
                brandsToIgnore = top2InsightsPerBrand.mapToSet { insight -> insight.brandUpdateBrandData.brandToken },
                paginationId = cursor.paginationId,
                isFirstPageLoad = isFirstPageLoad,
            )
        }

        val brandUpdatesInformation = retailerBrandInsightsConverter.getBrandInsightsForRecommendation(
            top2InsightsPerBrand,
            retailerToken,
            requestId,
            enrichProductTiles,
        ).map { it.toBrandUpdateInformation() }

        val stringCursor = RetailerInsightCursor.computeCursor(
            firstPageLoad = cursor.firstPageLoad,
            isLastInsightSeen = false,
            lastInsightAvailableAt = cursor.lastInsightAvailableAt,
            paginationId = cursor.paginationId,
        )

        return if (nextPageIncludesUnseen) {
            Pair(brandUpdatesInformation, stringCursor)
        } else {
            val (seenInsights, cursor) = fetchCursorBasedInsightsByRecency(
                cursor = cursor.copy(
                    isLastInsightSeen = true,
                ),
                retailerToken = retailerToken,
                requestId = requestId,
                pageSize = max(pageSize - top2InsightsPerBrand.size, 1),
                insightTypes = insightTypes,
                enrichProductTiles = enrichProductTiles,
            )
            Pair((brandUpdatesInformation + seenInsights).take(pageSize), cursor)
        }
    }

    private fun fetchCursorBasedInsightsByRecency(
        cursor: RetailerInsightCursor,
        retailerToken: Token<RETAILER>,
        requestId: String,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        enrichProductTiles: Boolean,
    ): Pair<List<BrandUpdateInformation>, String?> {
        val blockedExclusivityBrands = retailerZipCodeProtector.getBrands(retailerToken)

        val (insights, hasNextPage) = transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getRecencyCursorPaginatedInsights(
                session = session,
                retailerToken = retailerToken,
                // combine similar insights
                batchSize = pageSize * 4,
                brandsToIgnore = blockedExclusivityBrands,
                now = clock.currentDateTime(),
                cursor = cursor,
                toBrandProfileImage = wireAdapter::toWire,
                insightTypes = insightTypes,
            )
        }

        val condensedBrandInsightInformation = retailerBrandInsightsCondenser.collapseSimilarBrandUpdates(
            insights = insights,
            pageSize = pageSize,
        )

        // This is true if:
        // 1. if we have at least some current results
        // AND either:
        // 2a. The original query had more pages (hasNextPage), OR
        // 2b. The condensing step filtered out insights (meaning the last insight from the original
        //     query is not present in the condensed results, indicating some insights can still be fetched
        //     since order was maintained)
        val hasNextPageAfterCondensedStep = insights.isNotEmpty() && (
            hasNextPage ||
                insights.last().insightTokens.single() !in condensedBrandInsightInformation.last().insightTokens
            )

        val brandUpdatesInformation = retailerBrandInsightsConverter.getBrandInsightsForRecommendation(
            condensedBrandInsightInformation,
            retailerToken,
            requestId,
            enrichProductTiles,
        ).map { it.toBrandUpdateInformation() }

        val nextPageCursor = if (hasNextPageAfterCondensedStep) {
            RetailerInsightCursor.computeCursor(
                firstPageLoad = cursor.firstPageLoad,
                isLastInsightSeen = condensedBrandInsightInformation.last().isInsightSeen,
                lastInsightAvailableAt = condensedBrandInsightInformation.last().availableAt,
                paginationId = cursor.paginationId,
            )
        } else {
            null
        }
        return Pair(brandUpdatesInformation, nextPageCursor)
    }

    private fun getRelevantBrandsWithUnseenUpdates(
        pageSize: Int,
        retailerToken: Token<RETAILER>,
        requestId: String,
        insightTypes: Set<InsightType>?,
        useSessionIgnoreCache: Boolean,
        isFirstPageLoad: Boolean,
        paginationId: String?,
    ): List<Token<BRAND>> {
        val blockedExclusivityBrands = retailerZipCodeProtector.getBrands(retailerToken)
        val brandsShownOnEarlierPages = resolveBrandsShownOnEarlierPages(
            useSessionIgnoreCache = useSessionIgnoreCache,
            isFirstPageLoad = isFirstPageLoad,
            paginationId = paginationId,
        )
        val brandsWithUnseenUpdates = transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getFollowedBrandsWithUnseenUpdates(
                session = session,
                retailerToken = retailerToken,
                brandsToIgnore = blockedExclusivityBrands + brandsShownOnEarlierPages,
                now = clock.currentDateTime(),
                insightTypes = insightTypes,
                batchSize = MAX_RANKER_INPUT,
            )
        }

        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(wireCache.getRetailer(retailerToken)!!)

        return genericBrandTokenRecommenderFactory
            .create(
                retailer = recommenderRetailer,
                sourceName = javaClass.simpleName,
                initialEntities = brandsWithUnseenUpdates,
            )
            .rankWith(
                inferenceBrandRankerApplierFactory.create(
                    audience = recommenderRetailer,
                    data = InferenceBrandRankerApplier.InferenceBrandRankerApplierData(
                        maxBrandsToTake = pageSize,
                        requestId = requestId,
                    ),
                ),
            )
            .takeResults(pageSize) ?: listOf()
    }

    private fun resolveBrandsShownOnEarlierPages(
        useSessionIgnoreCache: Boolean,
        isFirstPageLoad: Boolean,
        paginationId: String?,
    ): Set<Token<BRAND>> {
        if (!useSessionIgnoreCache || isFirstPageLoad) return setOf()

        val userSessionToken = sessionDataProvider.get()?.userSessionToken ?: return setOf()
        return if (paginationId == null) {
            brandsToIgnoreUnseenUpdatesFromCache.get(userSessionToken).value ?: setOf()
        } else {
            brandsToIgnoreByPaginationCache.smembers(paginationId)
        }
    }

    private fun addBrandsToIgnoreUnseenUpdatesFrom(
        brandsToIgnore: Set<Token<BRAND>>,
        paginationId: String?,
        isFirstPageLoad: Boolean,
    ) {
        val sessionData = sessionDataProvider.get() ?: return
        val userSessionToken = sessionData.userSessionToken
        if (paginationId != null) {
            brandsToIgnoreByPaginationCache.sadd(paginationId, brandsToIgnore)
        }

        val legacyBrands = if (isFirstPageLoad) {
            setOf()
        } else {
            brandsToIgnoreUnseenUpdatesFromCache.get(userSessionToken).value ?: setOf()
        }
        brandsToIgnoreUnseenUpdatesFromCache.set(userSessionToken, legacyBrands + brandsToIgnore)
    }

    private fun resolvePaginationId(
        cursor: RetailerInsightCursor,
        isFirstPageLoad: Boolean,
        requestId: String,
    ): String? {
        val userSessionToken = sessionDataProvider.get()?.userSessionToken ?: return null
        if (isFirstPageLoad) {
            return paginationIdCodec.create(userSessionToken, cursor.firstPageLoad, requestId)
        }

        validatePaginationId(userSessionToken, cursor.firstPageLoad, cursor.paginationId)
        return cursor.paginationId
    }

    private fun validatePaginationId(
        userSessionToken: SessionToken,
        firstPageLoad: DateTime,
        paginationId: String?,
    ) {
        if (paginationId == null) return

        requireRequest(paginationIdCodec.isValid(userSessionToken, firstPageLoad, paginationId)) {
            "Invalid brand updates cursor"
        }
    }

    override fun getUnseenUpdatesCount(
        retailerToken: Token<RETAILER>,
        insightTypes: Set<InsightType>?,
    ): Long {
        val blockedExclusivityBrands = retailerZipCodeProtector.getBrands(retailerToken)
        val filteredInsightTypes = LayoutNewToFaireSourceInsightTypeFilter.filter(
            insightTypes = insightTypes,
            showNewToFaireSource = retailerBrandInsightsConverter.shouldShowNewToFaireSource(retailerToken),
        )

        return transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getUnseenUpdatesCount(
                session = session,
                now = clock.currentDateTime(),
                retailerToken = retailerToken,
                brandsToIgnore = blockedExclusivityBrands,
                insightTypes = filteredInsightTypes,
            )
        }
    }

    override fun getActiveInsightsForRetailerAndBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        insightType: InsightType,
        now: DateTime,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getPaginatedInsightsForRetailerAndBrands(
                session = session,
                now = now,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                pageNumber = 1,
                pageSize = brandTokens.size,
                insightTypes = setOf(insightType),
            ).results.mapToSet { it.brandToken }
        }
    }
}

private fun LayoutRetailerBrandInsightsConverter.BrandInsightRecommendationData.toBrandUpdateInformation(): BrandUpdateInformation =
    BrandUpdateInformation(
        productTiles = productTiles,
        cardInformation = cardInformation,
        brandToken = brandToken,
        insightTokens = insightTokens,
        isFirstSeenInsight = isFirstSeenInsight,
        isInsightSeen = isInsightSeen,
        insightTypeString = insightTypeString,
    )
