package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val ORDER_LOOKBACK_DAYS = 90
private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasRecentOrdersFetcher @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) {
    fun fetch(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, List<String>> {
        return try {
            fetchUnchecked(retailerTokens)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch thematic ideas recent orders",
                CustomLogDetails.metadata("retailerCount" to retailerTokens.size),
            )
            mapOf()
        }
    }

    private fun fetchUnchecked(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, List<String>> {
        if (retailerTokens.isEmpty()) return mapOf()
        val since = clock.currentDateTime().minusDays(ORDER_LOOKBACK_DAYS)
        val purchases = transactor.callReplicaReadOnly { session ->
            retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { row ->
                    addIn(row.cid.retailerToken, chunk)
                    add(
                        YawnRestrictions.or(
                            YawnRestrictions.ge(row.lastOrderedAt, since),
                            YawnRestrictions.ge(row.lastPendingAt, since),
                        ),
                    )
                    project(
                        ThematicIdeasRecentOrdersFetcher_RecentPurchaseProjection.create(
                            retailerToken = row.cid.retailerToken,
                            productToken = row.cid.productToken,
                            lastOrderedAt = row.lastOrderedAt,
                            lastPendingAt = row.lastPendingAt,
                        ),
                    )
                }.list()
            }
        }
        return purchases
            .groupBy { it.retailerToken }
            .mapValues { (_, rows) ->
                rows.asSequence()
                    .sortedWith(
                        compareByDescending<RecentPurchase> { it.lastActivityMillis() }.thenBy { it.productToken.id },
                    )
                    .take(ThematicIdeasGenerationDataBuilder.PRODUCT_TOKEN_FILL_TARGET)
                    .map { it.productToken.id }
                    .toList()
            }
    }

    private fun RecentPurchase.lastActivityMillis(): Long =
        maxOf(lastOrderedAt?.millis ?: 0, lastPendingAt?.millis ?: 0)

    @YawnProjection
    internal data class RecentPurchase(
        val retailerToken: Token<RETAILER>,
        val productToken: Token<PRODUCT>,
        val lastOrderedAt: DateTime?,
        val lastPendingAt: DateTime?,
    )
}
