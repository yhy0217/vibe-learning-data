package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartsDatabase
import com.faire.carts.persistence.Cursor
import com.faire.carts.persistence.PromoOrderBucket
import com.faire.carts.persistence.PromoOrderedBrandCartQueries
import com.faire.carts.persistence.PromoOrderedBrandCartRow
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.nullIfEmpty
import com.faire.common.toDateTime
import com.faire.common.toEpochMillis
import com.faire.common.toOffsetDateTime
import com.faire.common.toToken
import com.faire.core.EncodedCursor
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart.State
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val NO_CURSOR_BUCKET = -1L
private const val BUCKET_ENDING_SOON = 0L
private const val BUCKET_NEW = 1L
private const val BUCKET_REST = 2L
private const val FBF_FILTER_ANY = "ANY"
private const val FBF_FILTER_ONLY_FBF = "ONLY_FBF"
private const val FBF_FILTER_EXCLUDE_FBF = "EXCLUDE_FBF"

/**
 * Produces paginated brand carts ordered in SQL across three disjoint promo priority buckets
 * (ENDING_SOON -> NEW -> REST) when `ENABLE_ON_SALE_CART_PRIORITIZATION_261202` is enabled,
 * delegating to [PaginatedBrandCartsProducer] otherwise.
 *
 * The common path (no search/collaborator/review filters) runs a single PK-scoped merge join
 * via SQLDelight (`findPromoPrioritizedBrandCarts`), falling back to per-bucket Hibernate queries
 * when those rare filters require additional joins.
 *
 * Pagination is stateless and evaluates promo buckets against the current clock on each page
 * request (matching standard keyset pagination on mutable sort keys): if a cart changes buckets
 * between pages, a cart moving into an earlier bucket behind the cursor (e.g. REST -> ENDING_SOON)
 * is skipped, and a cart shown in an earlier bucket that ages into a later bucket
 * (e.g. NEW -> REST) can repeat once pagination reaches that bucket.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class PromoPrioritizedPaginatedBrandCartsProducer @Inject internal constructor(
    private val cartsDatabaseProvider: Provider<CartsDatabase>,
    private val clock: Clock,
    private val gson: Gson,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val paginatedBrandCartsProducer: PaginatedBrandCartsProducer,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        filterArguments: FilterArguments,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
    ): PaginatedBrandCartsData {
        val retrievalParams = validatedGetCartRequest.retrievalParams as? PaginatedFilteredBrandCartRetrievalParams
        if (!isOnSaleCartPrioritizationEnabled || retrievalParams == null) {
            return paginatedBrandCartsProducer.produces(validatedGetCartRequest, filterArguments)
        }

        val savedForLater = when {
            retrievalParams.savedForLater != null -> retrievalParams.savedForLater
            filterArguments.onlySavedForLater -> true
            else -> null
        }
        if (savedForLater == true) {
            return paginatedBrandCartsProducer.produces(validatedGetCartRequest, filterArguments)
        }

        val now = clock.currentDateTime()
        val endingSoonCutoff = now.plusDays(CartPromoStatusProducer.ENDING_SOON_MAX_DAYS)
        val newPromoCutoff = now.minusDays(CartPromoStatusProducer.NEW_MAX_DAYS)
        val decodedCursor = retrievalParams.cursor?.let { EncodedCursor(it).decode<Cursor>(gson) }
        val paginationId = decodedCursor?.paginationId ?: TokenCharGenerators.SECURE.generate(25)

        return transactor.callPrimaryReadOnly { session ->
            val (collected, hasMore) = if (canUseSingleQueryPath(filterArguments)) {
                fetchPageWithSingleQuery(
                    cartToken = validatedGetCartRequest.cartToken,
                    savedForLater = savedForLater,
                    hasFbfBenefits = retrievalParams.hasFbfBenefits,
                    onlyContainsSale = filterArguments.onlyContainsSale,
                    now = now,
                    endingSoonCutoff = endingSoonCutoff,
                    newPromoCutoff = newPromoCutoff,
                    decodedCursor = decodedCursor,
                    maxResults = retrievalParams.maxResults,
                )
            } else {
                fetchPageWithFilteredBucketLoop(
                    session = session,
                    cartToken = validatedGetCartRequest.cartToken,
                    savedForLater = savedForLater,
                    hasFbfBenefits = retrievalParams.hasFbfBenefits,
                    filterArguments = filterArguments,
                    now = now,
                    endingSoonCutoff = endingSoonCutoff,
                    newPromoCutoff = newPromoCutoff,
                    decodedCursor = decodedCursor,
                    maxResults = retrievalParams.maxResults,
                )
            }

            val tokens = collected.map { it.second.token }
            val orderedDbBrandCarts = if (tokens.isNotEmpty()) {
                val byToken = BrandCartQueries.findByCartTokenAndTokens(
                    session = session,
                    cartToken = validatedGetCartRequest.cartToken,
                    tokens = tokens,
                ).associateBy { it.token }
                tokens.mapNotNull { token -> byToken[token] }
                    .distinctBy { it.brandToken }
            } else {
                listOf()
            }
            val brandCarts = orderedDbBrandCarts.map { wireAdapter.toWire(it) }
            val brandTokensWithActiveRemovals = orderedDbBrandCarts
                .filter { it.hasActiveRemovalResolution }
                .mapToSet { it.brandToken }

            val nextCursor = if (hasMore && collected.isNotEmpty()) {
                val (lastBucket, lastRow) = collected.last()
                EncodedCursor.encode(
                    gson,
                    Cursor(
                        token = lastRow.token,
                        lastUpdatedByRetailerAt = lastRow.lastUpdatedByRetailerAt,
                        state = lastRow.state,
                        paginationId = paginationId,
                        promoOrderBucket = lastBucket,
                        promoOrderTimestamp = lastRow.promoOrderTimestamp,
                    ),
                ).value
            } else {
                null
            }

            PaginatedBrandCartsData(
                brandCarts = brandCarts,
                nextCursor = nextCursor,
                brandTokensWithActiveRemovals = brandTokensWithActiveRemovals,
            )
        }
    }

    private fun canUseSingleQueryPath(filterArguments: FilterArguments): Boolean {
        return filterArguments.query?.nullIfEmpty() == null &&
            filterArguments.collaboratorUserTokens.isEmpty() &&
            !filterArguments.submittedForReview
    }

    private fun fetchPageWithSingleQuery(
        cartToken: Token<CART>,
        savedForLater: Boolean?,
        hasFbfBenefits: Boolean?,
        onlyContainsSale: Boolean,
        now: DateTime,
        endingSoonCutoff: DateTime,
        newPromoCutoff: DateTime,
        decodedCursor: Cursor?,
        maxResults: Int,
    ): Pair<List<Pair<PromoOrderBucket, PromoOrderedBrandCartRow>>, Boolean> {
        val activeCursor = decodedCursor?.takeIf { cursor ->
            when (cursor.promoOrderBucket) {
                PromoOrderBucket.ENDING_SOON, PromoOrderBucket.NEW -> cursor.promoOrderTimestamp != null
                PromoOrderBucket.REST -> true
                null -> false
            }
        }
        val cursorBucket = when (activeCursor?.promoOrderBucket) {
            PromoOrderBucket.ENDING_SOON -> BUCKET_ENDING_SOON
            PromoOrderBucket.NEW -> BUCKET_NEW
            PromoOrderBucket.REST -> BUCKET_REST
            null -> NO_CURSOR_BUCKET
        }
        val hasFbfBenefitsFilter = when (hasFbfBenefits) {
            null -> FBF_FILTER_ANY
            true -> FBF_FILTER_ONLY_FBF
            false -> FBF_FILTER_EXCLUDE_FBF
        }

        val nowLocalDateTime = now.toOffsetDateTime().toLocalDateTime()
        val rows = cartsDatabaseProvider.get()
            .brandCartsQueries
            .findPromoPrioritizedBrandCarts(
                now = nowLocalDateTime,
                endingSoonCutoff = endingSoonCutoff.toOffsetDateTime().toLocalDateTime(),
                newPromoCutoff = newPromoCutoff.toOffsetDateTime().toLocalDateTime(),
                cartToken = cartToken.id,
                onlyActive = savedForLater == false,
                hasFbfBenefitsFilter = hasFbfBenefitsFilter,
                onlyContainsSale = onlyContainsSale,
                cursorBucket = cursorBucket,
                cursorPromoTimestamp = activeCursor?.promoOrderTimestamp?.toOffsetDateTime()?.toLocalDateTime()
                    ?: nowLocalDateTime,
                cursorLastUpdatedAt = activeCursor?.lastUpdatedByRetailerAt?.toOffsetDateTime()?.toLocalDateTime()
                    ?: nowLocalDateTime,
                cursorToken = activeCursor?.token?.id.orEmpty(),
                hasCursorState = activeCursor?.state != null,
                cursorState = activeCursor?.state?.name.orEmpty(),
                limit = maxResults.toLong() + 1L,
            )
            .executeAsList()

        val hasMore = rows.size > maxResults
        val collected = rows.take(maxResults).map { row ->
            val bucket = when (row.bucket) {
                BUCKET_ENDING_SOON -> PromoOrderBucket.ENDING_SOON
                BUCKET_NEW -> PromoOrderBucket.NEW
                else -> PromoOrderBucket.REST
            }
            bucket to PromoOrderedBrandCartRow(
                token = row.token.toToken(),
                lastUpdatedByRetailerAt = row.last_updated_by_retailer_at.toEpochMillis().toDateTime(),
                state = State.valueOf(row.state),
                promoOrderTimestamp = row.promo_order_timestamp?.toEpochMillis()?.toDateTime(),
            )
        }
        return collected to hasMore
    }

    private fun fetchPageWithFilteredBucketLoop(
        session: ReadSession,
        cartToken: Token<CART>,
        savedForLater: Boolean?,
        hasFbfBenefits: Boolean?,
        filterArguments: FilterArguments,
        now: DateTime,
        endingSoonCutoff: DateTime,
        newPromoCutoff: DateTime,
        decodedCursor: Cursor?,
        maxResults: Int,
    ): Pair<List<Pair<PromoOrderBucket, PromoOrderedBrandCartRow>>, Boolean> {
        val startBucket = decodedCursor?.promoOrderBucket ?: PromoOrderBucket.ENDING_SOON
        val buckets = PromoOrderBucket.entries.dropWhile { it != startBucket }
        val collected = mutableListOf<Pair<PromoOrderBucket, PromoOrderedBrandCartRow>>()
        var hasMore = false

        for ((bucketIndex, bucket) in buckets.withIndex()) {
            val remaining = maxResults - collected.size
            if (remaining == 0) {
                val probe = fetchBucketRows(
                    session = session,
                    bucket = bucket,
                    cartToken = cartToken,
                    savedForLater = savedForLater,
                    hasFbfBenefits = hasFbfBenefits,
                    filterArguments = filterArguments,
                    now = now,
                    endingSoonCutoff = endingSoonCutoff,
                    newPromoCutoff = newPromoCutoff,
                    cursor = null,
                    maxResults = 1,
                )
                if (probe.isNotEmpty()) {
                    hasMore = true
                    break
                }
                continue
            }

            val bucketCursor = if (bucketIndex == 0) decodedCursor else null
            val rows = fetchBucketRows(
                session = session,
                bucket = bucket,
                cartToken = cartToken,
                savedForLater = savedForLater,
                hasFbfBenefits = hasFbfBenefits,
                filterArguments = filterArguments,
                now = now,
                endingSoonCutoff = endingSoonCutoff,
                newPromoCutoff = newPromoCutoff,
                cursor = bucketCursor,
                maxResults = remaining + 1,
            )
            val pageRows = rows.take(remaining)
            for (row in pageRows) {
                collected.add(bucket to row)
            }
            if (rows.size > remaining) {
                hasMore = true
                break
            }
        }
        return collected to hasMore
    }

    private fun fetchBucketRows(
        session: ReadSession,
        bucket: PromoOrderBucket,
        cartToken: Token<CART>,
        savedForLater: Boolean?,
        hasFbfBenefits: Boolean?,
        filterArguments: FilterArguments,
        now: DateTime,
        endingSoonCutoff: DateTime,
        newPromoCutoff: DateTime,
        cursor: Cursor?,
        maxResults: Int,
    ): List<PromoOrderedBrandCartRow> {
        return when (bucket) {
            PromoOrderBucket.ENDING_SOON -> PromoOrderedBrandCartQueries.getEndingSoonBrandCartRows(
                session = session,
                cartToken = cartToken,
                hasFbfBenefits = hasFbfBenefits,
                includeAutoRemovedBrandCarts = true,
                filterArguments = filterArguments,
                now = now,
                endingSoonCutoff = endingSoonCutoff,
                cursor = cursor,
                maxResults = maxResults,
            )
            PromoOrderBucket.NEW -> PromoOrderedBrandCartQueries.getNewPromoBrandCartRows(
                session = session,
                cartToken = cartToken,
                hasFbfBenefits = hasFbfBenefits,
                includeAutoRemovedBrandCarts = true,
                filterArguments = filterArguments,
                now = now,
                endingSoonCutoff = endingSoonCutoff,
                newPromoCutoff = newPromoCutoff,
                cursor = cursor,
                maxResults = maxResults,
            )
            PromoOrderBucket.REST -> PromoOrderedBrandCartQueries.getRestPromoOrderedBrandCartRows(
                session = session,
                cartToken = cartToken,
                savedForLater = savedForLater,
                hasFbfBenefits = hasFbfBenefits,
                includeAutoRemovedBrandCarts = true,
                filterArguments = filterArguments,
                now = now,
                endingSoonCutoff = endingSoonCutoff,
                newPromoCutoff = newPromoCutoff,
                cursor = cursor,
                maxResults = maxResults,
            )
        }
    }
}
