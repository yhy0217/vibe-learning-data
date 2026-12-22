package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.mapToSet
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.proto.data.Image
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.retailers.insights.BrandUpdateBrandData
import com.faire.retailers.insights.BrandUpdateInsightData
import com.faire.retailers.insights.RetailerInsightCursor
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull
import org.joda.time.DateTime

internal object RetailerBrandInsightQueries : EntityWithTokenQueries<DbRetailerBrandInsight, RETAILER_BRAND_INSIGHT>(
    DbRetailerBrandInsight::class.java,
) {
    fun getPaginatedInsightsForRetailerAndBrands(
        session: ReadSession,
        now: DateTime,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        pageNumber: Int,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
    ): QueryResultWithTotalCount<DbRetailerBrandInsight> {
        if (brandTokens.isEmpty()) {
            return QueryResultWithTotalCount(0L, listOf())
        }
        return findAvailableByRetailerAndBrandsCriteria(
            session = session,
            now = now,
            retailerToken = retailerToken,
            brandTokens = brandTokens,
        )
            .applyFilter { insights ->
                if (insightTypes != null) {
                    addIn(insights.type, insightTypes)
                }
            }
            .listWithTotalResults(
                page = PageNumber.oneIndexed(pageNumber) / pageSize,
                orders = listOf({ YawnQueryOrder.desc(availableAt) }, { YawnQueryOrder.desc(token) }),
                uniqueColumn = { token },
            )
    }

    fun getUnseenUpdatesCount(
        session: ReadSession,
        now: DateTime,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
        insightTypes: Set<InsightType>? = null,
    ): Long {
        val seenInsightTokens = Yawn.createProjectedDetachedCriteria(DbRetailerInsightViewTable) { views ->
            addEq(views.cid.retailerToken, retailerToken)
            project(views.cid.insightToken)
        }
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            withFollowedBrands(row, retailerToken, brandsToIgnore)
            addEq(row.deleted, false)
            insightTypes?.let { addIn(row.type, it) }
            addLe(row.availableAt, now)
            addGt(row.expiresAt, now)
            addNotIn(row.token, seenInsightTokens)
        }.rowCount()
    }

    fun getRelevancyCursorPaginatedInsights(
        session: ReadSession,
        batchSize: Int,
        retailerToken: Token<RETAILER>,
        brandTokensForUnseen: Set<Token<BRAND>>,
        now: DateTime,
        toBrandProfileImage: (DbLayoutImage) -> Image,
        insightTypes: Set<InsightType>?,
    ): List<BrandUpdateInsightData> {
        // Step 1: Fetch unseen insights (not seen before first page load)
        val unseenResults = getUnseenInsights(
            session = session,
            batchSize = batchSize,
            retailerToken = retailerToken,
            brandTokens = brandTokensForUnseen,
            brandsToIgnore = setOf(),
            now = now,
            availableAt = now,
            notSeenAfter = now,
            insightTypes = insightTypes,
        )

        // Step 2: Map to BrandUpdateInsightData
        return convertToBrandUpdateInsightsData(
            session = session,
            unseenResults = unseenResults,
            seenResults = listOf(),
            toBrandProfileImage = toBrandProfileImage,
        )
    }

    fun getRecencyCursorPaginatedInsights(
        session: ReadSession,
        batchSize: Int,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
        now: DateTime,
        cursor: RetailerInsightCursor,
        toBrandProfileImage: (DbLayoutImage) -> Image,
        insightTypes: Set<InsightType>?,
    ): Pair<List<BrandUpdateInsightData>, Boolean> {
        // Cursor over-fetching to minimize empty cursor
        val overFetchedBatchSize = batchSize + 1

        // Step 1: Fetch unseen insights (not seen before first page load)
        val unseenResults = if (!cursor.isLastInsightSeen) {
            getUnseenInsights(
                session = session,
                batchSize = overFetchedBatchSize,
                retailerToken = retailerToken,
                brandTokens = null,
                brandsToIgnore = brandsToIgnore,
                now = now,
                availableAt = cursor.lastInsightAvailableAt,
                notSeenAfter = cursor.firstPageLoad,
                insightTypes = insightTypes,
            )
        } else {
            listOf()
        }

        // Step 2: If needed, fetch seen insights to fill remaining page
        val remaining = overFetchedBatchSize - unseenResults.size
        val seenResults = if (remaining > 0) {
            getSeenInsights(
                session = session,
                batchSize = remaining,
                retailerToken = retailerToken,
                brandsToIgnore = brandsToIgnore,
                now = now,
                cursor = cursor,
                insightTypes = insightTypes,
            )
        } else {
            listOf()
        }

        // Step 3: Map to BrandUpdateInsightData
        val insightData = convertToBrandUpdateInsightsData(
            session = session,
            unseenResults = unseenResults,
            seenResults = seenResults,
            toBrandProfileImage = toBrandProfileImage,
        )
        return if (insightData.size == overFetchedBatchSize) {
            Pair(insightData.take(batchSize), true)
        } else {
            Pair(insightData, false)
        }
    }

    fun getFollowedBrandsWithUnseenUpdates(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
        now: DateTime,
        insightTypes: Set<InsightType>?,
        batchSize: Int,
    ): List<Token<BRAND>> {
        val seenInsightTokens = Yawn.createProjectedDetachedCriteria(DbRetailerInsightViewTable) { views ->
            addEq(views.cid.retailerToken, retailerToken)
            project(views.cid.insightToken)
        }
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            withFollowedBrands(row, retailerToken, brandsToIgnore)
            addEq(row.deleted, false)
            insightTypes?.let { addIn(row.type, it) }
            addLe(row.availableAt, now)
            addGt(row.expiresAt, now)
            addNotIn(row.token, seenInsightTokens)
        }.applyProjection { project(it.brandToken) }.distinct()
            .maxResults(batchSize)
            .list()
    }

    fun hasAvailableInsightsFromFollowedBrands(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        now: DateTime,
    ): Boolean {
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            withFollowedBrands(row, retailerToken, setOf())
            addEq(row.deleted, false)
            addLe(row.availableAt, now)
            addGt(row.expiresAt, now)
        }.exists()
    }

    private fun getUnseenInsights(
        session: ReadSession,
        batchSize: Int,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>?,
        brandsToIgnore: Set<Token<BRAND>>,
        now: DateTime,
        availableAt: DateTime,
        notSeenAfter: DateTime,
        insightTypes: Set<InsightType>?,
    ): List<DbRetailerBrandInsight> {
        if (brandTokens?.isEmpty() == true) {
            return listOf()
        }

        val seenInsightTokensBefore = Yawn.createProjectedDetachedCriteria(DbRetailerInsightViewTable) { views ->
            addEq(views.cid.retailerToken, retailerToken)
            addLt(views.createdAt, notSeenAfter)
            project(views.cid.insightToken)
        }
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            if (brandTokens == null) {
                withFollowedBrands(row, retailerToken, brandsToIgnore)
            } else {
                addIn(row.brandToken, brandTokens)
            }
            addEq(row.deleted, false)
            addLt(row.availableAt, availableAt)
            addGt(row.expiresAt, now)
            insightTypes?.let { addIn(row.type, it) }
            orderDesc(row.availableAt)
            orderAsc(row.token)
            addNotIn(row.token, seenInsightTokensBefore)
        }.maxResults(batchSize)
            .list()
    }

    private fun getSeenInsights(
        session: ReadSession,
        batchSize: Int,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
        now: DateTime,
        cursor: RetailerInsightCursor,
        insightTypes: Set<InsightType>?,
    ): List<DbRetailerBrandInsight> {
        val seenInsightTokensBeforeFirstPageLoad = Yawn.createProjectedDetachedCriteria(DbRetailerInsightViewTable) { views ->
            addEq(views.cid.retailerToken, retailerToken)
            addLt(views.createdAt, cursor.firstPageLoad)
            project(views.cid.insightToken)
        }
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            withFollowedBrands(row, retailerToken, brandsToIgnore)
            addEq(row.deleted, false)
            if (cursor.isLastInsightSeen) {
                addLt(row.availableAt, cursor.lastInsightAvailableAt)
            }
            insightTypes?.let { addIn(row.type, it) }
            addGt(row.expiresAt, now)
            orderDesc(row.availableAt)
            orderAsc(row.token)
            addIn(row.token, seenInsightTokensBeforeFirstPageLoad)
        }.maxResults(batchSize)
            .list()
    }

    private fun convertToBrandUpdateInsightsData(
        session: ReadSession,
        unseenResults: List<DbRetailerBrandInsight>,
        seenResults: List<DbRetailerBrandInsight>,
        toBrandProfileImage: (DbLayoutImage) -> Image,
    ): List<BrandUpdateInsightData> {
        val combined = unseenResults + seenResults
        val seenTokens = seenResults.mapToSet { it.token }
        val brandTokens = combined.mapToSet { it.brandToken }
        val brandsByToken = session.createYawnCriteria(DbBrandTable) { row ->
            addIn(row.token, brandTokens)
        }.list().associateBy { it.token }
        return combined.map { insight ->
            val brand = brandsByToken[insight.brandToken]
            BrandUpdateInsightData(
                insightTokens = listOf(insight.token),
                isInsightSeen = insight.token in seenTokens,
                isFirstSeenInsight = false, // TODO: remove this since it is not used
                availableAt = insight.availableAt,
                type = insight.type,
                content = insight.content!!,
                brandUpdateBrandData = BrandUpdateBrandData(
                    brandToken = insight.brandToken,
                    brandName = brand!!.name,
                    brandProfileImage = brand.profileImage?.let(toBrandProfileImage),
                    brandShipsFromCountry = brand.shipsFromCountry,
                    brandBasedIn = brand.basedInCountry,
                ),
            )
        }
    }

    private fun findAvailableByRetailerAndBrandsCriteria(
        session: ReadSession,
        now: DateTime,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): EntityYawnQueryBuilder<DbRetailerBrandInsight, DbRetailerBrandInsightTableDefType> {
        return session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
            withRetailerTokenOrNull(row, retailerToken)
            addIn(row.brandToken, brandTokens)
            addEq(row.deleted, false)
            addLe(row.availableAt, now)
            addGt(row.expiresAt, now)
        }
    }

    private fun DbRetailerBrandInsightEntityQueryScope.withFollowedBrands(
        row: DbRetailerBrandInsightTableDefType,
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>>,
    ) {
        val mutedBrands = Yawn.createProjectedDetachedCriteria(DbRetailerBrandInsightPreferenceTable) { preferences ->
            addEq(preferences.cid.retailerToken, retailerToken)
            addEq(preferences.isMuted, true)
            project(preferences.cid.brandToken)
        }
        val followedBrands = Yawn.createProjectedDetachedCriteria(DbRetailerBrandFollowTable) { follows ->
            addEq(follows.cid.retailerToken, retailerToken)
            addEq(follows.deleted, false)
            addNotIn(follows.cid.brandToken, mutedBrands)
            addNotIn(follows.cid.brandToken, brandsToIgnore)
            project(follows.cid.brandToken)
        }
        addIn(row.brandToken, followedBrands)
    }

    private fun DbRetailerBrandInsightEntityQueryScope.withRetailerTokenOrNull(
        row: DbRetailerBrandInsightTableDefType,
        retailerToken: Token<RETAILER>?,
    ) {
        if (retailerToken == null) {
            addOr(isNull(row.retailerToken))
        } else {
            addOr(
                isNull(row.retailerToken), // null retailerToken means every retailer can see this insight
                eq(row.retailerToken, retailerToken),
            )
        }
    }
}
