package com.faire.carts.persistence

import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.filter_sections.FilterArguments
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.nullIfEmpty
import com.faire.common.safeSubList
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCart.State.ACTIVE
import com.faire.proto.carts.BrandCart.State.CHECKED_OUT
import com.faire.proto.carts.BrandCart.State.SAVED_FOR_LATER
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.yawn.criteria.query.YawnQueryScopeWithOrder
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import com.faire.yawn.query.YawnRestrictions.eq
import org.joda.time.DateTime

internal object BrandCartQueries : EntityWithTokenQueries<DbBrandCart, BRAND_CART>(DbBrandCart::class.java) {
    fun findByCartTokenAndTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        tokens: Collection<Token<BRAND_CART>>,
    ): List<DbBrandCart> {
        if (tokens.isEmpty()) return listOf()
        return tokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { tokenChunk ->
            session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addIn(brandCarts.token, tokenChunk)
            }.list()
        }
    }

    fun getPaginatedBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        savedForLater: Boolean?,
        hasFbfBenefits: Boolean?,
        cursor: Cursor?,
        maxResults: Int,
        includeAutoRemovedBrandCarts: Boolean,
        filterArguments: FilterArguments,
    ): QueryResults {
        // we need retrieve distinct brand cart tokens to deduplicate the results because we are joining with cart items
        val brandCartTokens = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            getBrandCartBaseCriteria(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = when (savedForLater) {
                    null -> null
                    true -> setOf(BrandCart.State.SAVED_FOR_LATER)
                    false -> setOf(BrandCart.State.ACTIVE)
                },
                hasFbfBenefits = hasFbfBenefits,
                collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                submittedForReview = filterArguments.submittedForReview,
                query = filterArguments.query,
                includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
            )

            addBrandCartFilterCriteria(brandCarts, filterArguments)

            if (cursor != null) {
                if (cursor.state != null) {
                    // Cursor pagination with state ordering:
                    // state ASC, lastUpdatedByRetailerAt DESC, token ASC
                    addOr(
                        YawnRestrictions.gt(brandCarts.state, cursor.state),
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.state, cursor.state),
                            YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                        ),
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.state, cursor.state),
                            YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                            YawnRestrictions.gt(brandCarts.token, cursor.token),
                        ),
                    )
                } else {
                    // Legacy cursor without state: lastUpdatedByRetailerAt DESC, token ASC
                    addOr(
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                            YawnRestrictions.gt(brandCarts.token, cursor.token),
                        ),
                        YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                    )
                }
            }
            orderAsc(brandCarts.state)
            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
            project(
                BrandCartTokenAndLastUpdatedByRetailerAtProjection.create(
                    token = brandCarts.token,
                    lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                    state = brandCarts.state,
                ),
            )
        }.distinct().maxResults(maxResults + 1).list().map { it.token }

        val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addIn(brandCarts.token, brandCartTokens)
            orderAsc(brandCarts.state)
            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
        }.list()

        val results = dbBrandCarts.safeSubList(0, maxResults)

        val nextCursor = if (dbBrandCarts.size == maxResults + 1) {
            val lastResult = results.last()
            Cursor(
                token = lastResult.token,
                lastUpdatedByRetailerAt = lastResult.lastUpdatedByRetailerAt,
                state = lastResult.state,
                paginationId = cursor?.paginationId ?: TokenCharGenerators.SECURE.generate(25),
            )
        } else {
            null
        }
        return QueryResults(
            dbBrandCarts = dbBrandCarts.safeSubList(0, maxResults),
            cursor = nextCursor,
        )
    }

    fun getTotalBrandCartsByState(
        session: ReadSession,
        cartToken: Token<CART>,
        collaboratorUserTokens: List<Token<USER>>,
        submittedForReview: Boolean = false,
        query: String?,
        includeAutoRemovedBrandCarts: Boolean,
    ): Map<BrandCart.State, Long> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            getBrandCartBaseCriteria(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = setOf(BrandCart.State.ACTIVE, BrandCart.State.SAVED_FOR_LATER),
                collaboratorUserTokens = collaboratorUserTokens,
                submittedForReview = submittedForReview,
                query = query,
                includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
            )
            project(
                TotalCountByBrandCartStateProjection.create(
                    state = YawnProjections.groupBy(brandCarts.state),
                    count = YawnProjections.countDistinct(brandCarts.token),
                ),
            )
        }.list().associate { it.state to it.count }
    }

    fun getActiveBrandCartsCount(session: ReadSession, cartToken: Token<CART>): Long {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            allBrandCarts(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = setOf(BrandCart.State.ACTIVE, BrandCart.State.SAVED_FOR_LATER),
                includeAutoRemovedBrandCarts = true,
            )
            project(YawnProjections.countDistinct(brandCarts.token))
        }.uniqueResult() ?: 0
    }

    fun getActiveBrandCartsWithFulfilledByFaireBenefitsCount(
        session: ReadSession,
        cartToken: Token<CART>,
        collaboratorUserTokens: List<Token<USER>>,
        submittedForReview: Boolean = false,
        query: String?,
        includeAutoRemovedBrandCarts: Boolean,
    ): Long {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            getBrandCartBaseCriteria(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = setOf(BrandCart.State.ACTIVE),
                collaboratorUserTokens = collaboratorUserTokens,
                submittedForReview = submittedForReview,
                query = query,
                includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
            )
            addEq(brandCarts.fulfilledByFaireBenefitsType, FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
            project(YawnProjections.countDistinct(brandCarts.token))
        }.uniqueResult()!!
    }

    fun getRequestedShipDatesByBrandToken(
        session: ReadSession,
        cartToken: Token<CART>,
    ): Map<String, Long> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addEq(brandCarts.state, BrandCart.State.ACTIVE)
            project(
                RequestedShipDateAndBrandTokenProjection.create(
                    requestedShipDate = brandCarts.requestedShipDate,
                    brandToken = brandCarts.brandToken,
                ),
            )
        }.list()
            .mapNotNull {
                it.requestedShipDate?.let { requestedShipDate -> it.brandToken.id to requestedShipDate.millis }
            }
            .toMap()
    }

    fun getBrandTokensWithFulfilledByFaireBenefits(
        session: ReadSession,
        cartToken: Token<CART>,
        includeSavedForLater: Boolean,
    ): List<Token<BRAND>> {
        val states = if (includeSavedForLater) {
            setOf(BrandCart.State.ACTIVE, BrandCart.State.SAVED_FOR_LATER)
        } else {
            setOf(BrandCart.State.ACTIVE)
        }
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            allBrandCarts(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = states,
                includeAutoRemovedBrandCarts = true,
            )
            addEq(brandCarts.fulfilledByFaireBenefitsType, FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
            project(brandCarts.brandToken)
        }.list()
    }

    fun getActiveBrandCartWithRetailer(
        session: ReadSession,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): DbBrandCart? {
        val cartToken = session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.cartToken)
        }.uniqueResult() ?: return null
        return session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addEq(brandCarts.brandToken, brandToken)
            addNotEq(brandCarts.state, CHECKED_OUT)
        }.maxBy { updatedAt }
    }

    fun getBrandTokensInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        maxResults: Int,
        includeAutoRemovedBrandCarts: Boolean,
        excludeFbfBenefitBrands: Boolean,
        sortBrandCartsBy: List<BrandCartsSortBy>? = null,
    ): Set<Token<BRAND>> {
        val hasFbfBenefits = if (excludeFbfBenefitBrands) false else null
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            getBrandCartBaseCriteria(
                brandCarts = brandCarts,
                cartToken = cartToken,
                states = null,
                collaboratorUserTokens = listOf(),
                submittedForReview = false,
                hasFbfBenefits = hasFbfBenefits,
                query = null,
                includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
            )
            if (sortBrandCartsBy == null) {
                orderAsc(brandCarts.token)
            } else {
                addBrandCartSorting(brandCarts, sortBrandCartsBy)
            }
            project(brandCarts.brandToken)
        }.maxResults(maxResults).set()
    }

    fun getDbBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
        sortBrandCartsBy: List<BrandCartsSortBy>,
        savedForLater: Boolean? = null,
        hasFbfBenefits: Boolean? = null,
    ): QueryResults {
        val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addIsNull(brandCarts.checkedOutAt)
            if (brandTokens.isNotEmpty()) {
                addIn(brandCarts.brandToken, brandTokens)
            } else if (savedForLater != null) {
                addEq(brandCarts.state, if (savedForLater) BrandCart.State.SAVED_FOR_LATER else BrandCart.State.ACTIVE)
            }
            if (hasFbfBenefits != null) {
                if (hasFbfBenefits) {
                    addEq(brandCarts.fulfilledByFaireBenefitsType, FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
                } else {
                    addOr(
                        YawnRestrictions.isNull(brandCarts.fulfilledByFaireBenefitsType),
                        YawnRestrictions.ne(
                            brandCarts.fulfilledByFaireBenefitsType,
                            FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                        ),
                    )
                }
            }
            addBrandCartSorting(brandCarts, sortBrandCartsBy)
        }.list()
        return QueryResults(
            dbBrandCarts = dbBrandCarts,
            cursor = null,
        )
    }

    /**
     * Used to populate the response for the faire source cart preview.
     */
    fun getDbBrandCartsForFbF(
        session: ReadSession,
        cartToken: Token<CART>,
        sortBrandCartsBy: List<BrandCartsSortBy>,
        includeSavedForLater: Boolean = false,
    ): QueryResults {
        val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addIsNull(brandCarts.checkedOutAt)
            // For the fulfilled by faire cart, we want to include brand carts that have auto removed items.
            addIsNotNull(brandCarts.fulfilledByFaireBenefitsType)
            addOr(
                YawnRestrictions.eq(brandCarts.hasPositiveQuantityItem, true),
                YawnRestrictions.eq(brandCarts.hasActiveRemovalResolution, true),
            )
            addIn(brandCarts.state, if (includeSavedForLater) setOf(ACTIVE, SAVED_FOR_LATER) else setOf(ACTIVE))
            addBrandCartSorting(brandCarts, sortBrandCartsBy)
        }.list()
        return QueryResults(
            dbBrandCarts = dbBrandCarts,
            cursor = null,
        )
    }

    fun filterBrandsInCart(session: ReadSession, cartToken: Token<CART>, brandTokens: Collection<Token<BRAND>>): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            allBrandCarts(brandCarts, cartToken, states = null, includeAutoRemovedBrandCarts = false)
            addIn(brandCarts.brandToken, brandTokens)
            project(brandCarts.brandToken)
        }.set()
    }

    fun getBrandCartData(
        session: ReadSession,
        brandCartToken: Token<BRAND_CART>,
    ): BrandCartData? {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.token, brandCartToken)
            project(
                BrandCartQueries_BrandCartDataProjection.create(
                    cartToken = brandCarts.cartToken,
                    brandToken = brandCarts.brandToken,
                    retailerToken = brandCarts.retailerToken,
                ),
            )
        }.uniqueResult()
    }

    fun getCartToken(session: ReadSession, brandCartToken: Token<BRAND_CART>): Token<CART> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.token, brandCartToken)
            project(brandCarts.cartToken)
        }.uniqueResult()!!
    }

    /**
     * Reads one bounded page of the brand's active (unchecked-out) cart tokens, so large brands can be
     * cursor-paginated instead of loaded all at once.
     */
    fun getActiveBrandCartTokensByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        startAfterBrandCartToken: Token<BRAND_CART>?,
        pageSize: Int,
    ): List<Token<BRAND_CART>> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.brandToken, brandToken)
            addIsNull(brandCarts.checkedOutAt)
            if (startAfterBrandCartToken != null) {
                addGt(brandCarts.token, startAfterBrandCartToken)
            }
            orderAsc(brandCarts.token)
            project(brandCarts.token)
        }.maxResults(pageSize).list()
    }

    fun <SOURCE : Any> YawnQueryScopeWithWhere<SOURCE, *>.addBaseAggregationCriteria(
        brandCarts: DbBrandCartTableDef<SOURCE>,
        cartToken: Token<CART>,
    ) {
        addEq(brandCarts.cartToken, cartToken)
        addNotEq(brandCarts.state, BrandCart.State.CHECKED_OUT)
        addOr(
            eq(brandCarts.hasPositiveQuantityItem, true),
            eq(brandCarts.hasActiveRemovalResolution, true),
        )
    }

    fun <SOURCE : Any> YawnQueryScopeWithOrder<SOURCE, *>.addBrandCartSorting(
        brandCarts: DbBrandCartTableDef<SOURCE>,
        sortBrandCartsBy: List<BrandCartsSortBy>,
    ) {
        for (sortBy in sortBrandCartsBy.ifEmpty { listOf(BrandCartsSortBy.LAST_ITEM_ADDED_AT) }) {
            when (sortBy) {
                BrandCartsSortBy.STATE -> orderAsc(brandCarts.state)
                BrandCartsSortBy.UPDATED_AT -> orderDesc(brandCarts.lastUpdatedByRetailerAt)
                BrandCartsSortBy.LAST_ITEM_ADDED_AT -> orderDesc(brandCarts.lastItemAddedAt)
                BrandCartsSortBy.BRAND_CARTS_SORT_BY_UNKNOWN -> {} // No-op
            }
        }
        orderAsc(brandCarts.brandToken)
    }

    internal fun DbBrandCartProjectedQueryScope<*>.getBrandCartBaseCriteria(
        brandCarts: DbBrandCartTableDefType,
        cartToken: Token<CART>,
        states: Set<BrandCart.State>?,
        collaboratorUserTokens: List<Token<USER>>,
        submittedForReview: Boolean,
        hasFbfBenefits: Boolean? = null,
        query: String?,
        includeAutoRemovedBrandCarts: Boolean,
    ) {
        allBrandCarts(brandCarts, cartToken, states, includeAutoRemovedBrandCarts)
        if (hasFbfBenefits != null) {
            if (hasFbfBenefits) {
                addEq(brandCarts.fulfilledByFaireBenefitsType, FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
            } else {
                addOr(
                    YawnRestrictions.isNull(brandCarts.fulfilledByFaireBenefitsType),
                    YawnRestrictions.ne(
                        brandCarts.fulfilledByFaireBenefitsType,
                        FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                    ),
                )
            }
        }
        if (collaboratorUserTokens.isNotEmpty()) {
            val brandCartCollaborators = join(brandCarts.brandCartCollaborators)
            addIn(brandCartCollaborators.userToken, collaboratorUserTokens)
        }
        if (submittedForReview) {
            val brandCartReviewEvents = join(brandCarts.brandCartReviewEvents)
            addEq(brandCartReviewEvents.type, BrandCartReviewEventType.REVIEW)
        }
        if (query?.nullIfEmpty() != null) {
            val items = join(brandCarts._items)
            val products = join(items.product)
            val productOptions = join(items.productOption)
            val brands = join(items.brand)
            val globalTradeItemNumberRestriction = if (GlobalTradeItemNumber.create(query) is GlobalTradeItemNumber) {
                YawnRestrictions.eq(productOptions.globalTradeItemNumber, GlobalTradeItemNumber.createOrThrow(query))
            } else {
                null
            }
            val queryRestrictions = listOfNotNull(
                YawnRestrictions.iLike(brands.name, "%$query%"),
                YawnRestrictions.iLike(products.name, "%$query%"),
                YawnRestrictions.iLike(productOptions.brandCode, "%$query%"),
                globalTradeItemNumberRestriction,
            )
            addOr(queryRestrictions)
        }
    }

    private fun DbBrandCartProjectedQueryScope<*>.addBrandCartFilterCriteria(
        brandCarts: DbBrandCartTableDefType,
        filterArgs: FilterArguments,
    ) {
        if (filterArgs.onlyContainsSale) {
            val details = join(brandCarts.brandCartDetails)
            addEq(details.containsSale, true)
        }
    }

    private fun YawnQueryScopeWithWhere<DbBrandCart, DbBrandCart>.allBrandCarts(
        brandCarts: DbBrandCartTableDefType,
        cartToken: Token<CART>,
        states: Set<BrandCart.State>?,
        includeAutoRemovedBrandCarts: Boolean,
    ) {
        addEq(brandCarts.cartToken, cartToken)
        addIsNull(brandCarts.checkedOutAt)
        if (states != null) {
            addIn(brandCarts.state, states)
        }
        if (includeAutoRemovedBrandCarts) {
            addOr(
                YawnRestrictions.eq(brandCarts.hasPositiveQuantityItem, true),
                YawnRestrictions.eq(brandCarts.hasActiveRemovalResolution, true),
            )
        } else {
            addEq(brandCarts.hasPositiveQuantityItem, true)
        }
    }

    @YawnProjection
    data class BrandCartData(
        val cartToken: Token<CART>,
        val brandToken: Token<BRAND>,
        val retailerToken: Token<RETAILER>?,
    )
}

internal data class QueryResults(
    val dbBrandCarts: List<DbBrandCart>,
    val cursor: Cursor?,
)

internal enum class PromoOrderBucket {
    ENDING_SOON,
    NEW,
    REST,
}

internal data class Cursor(
    val token: Token<BRAND_CART>,
    val lastUpdatedByRetailerAt: DateTime,
    val state: BrandCart.State? = null,
    val paginationId: String? = null,
    val promoOrderBucket: PromoOrderBucket? = null,
    val promoOrderTimestamp: DateTime? = null,
)

@YawnProjection
internal data class BrandCartTokenAndLastUpdatedByRetailerAt(
    val token: Token<BRAND_CART>,
    val lastUpdatedByRetailerAt: DateTime,
    val state: BrandCart.State,
)

@YawnProjection
internal data class RequestedShipDateAndBrandToken(
    val brandToken: Token<BRAND>,
    val requestedShipDate: DateTime? = null,
)

@YawnProjection
internal data class TotalCountByBrandCartState(
    val state: BrandCart.State,
    val count: Long,
)
