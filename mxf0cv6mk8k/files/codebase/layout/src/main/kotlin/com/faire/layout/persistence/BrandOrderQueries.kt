package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.orders.brand_orders.BrandOrderStateConstants
import com.faire.orders.brand_orders.BrandOrderStateConstants.CANCELED_OR_BACKORDERED_STATES
import com.faire.orders.brand_orders.BrandOrderStateConstants.PAST_BRAND_CONTACTED_STATES
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QuerySource
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Invoice
import com.faire.proto.data.Order
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@YawnProjection
internal data class BrandOrderProductTokenAndTime(
    val productToken: Token<PRODUCT>,
    val lastOrderAt: DateTime,
)

/**
 * The replicated fields the brand-ordered H3 cell map decides over. Read from the row rather than the event so that
 * a superseded event delivered late cannot record an order whose current state no longer qualifies.
 */
@YawnProjection
internal data class BrandOrderProximityInsightRow(
    val brandToken: Token<BRAND>,
    val retailerToken: Token<RETAILER>,
    val state: BrandOrder.State,
    val isElevateOrder: Boolean,
    val isSampleOrder: Boolean,
    val sourceCreatedAt: DateTime,
)

/**
 * A brand order that may count toward exclusivity commitment spend. The amount fields can be null on older rows.
 */
@YawnProjection
internal data class ExclusivityCommitmentSpendBrandOrderRow(
    val token: Token<BRAND_ORDER>,
    val sourceCreatedAt: DateTime,
    val retailerItemsTotalAfterItemLevelDiscountMinor: Long?,
    val retailerBrandFundedOrderLevelDiscountsMinor: Long?,
    val retailerCurrency: CurrencyUnit?,
    val originalBrandOrderToken: Token<BRAND_ORDER>?,
)

internal object BrandOrderQueries : EntityWithTokenQueries<DbBrandOrder, BRAND_ORDER>(DbBrandOrder::class.java) {
    /**
     * Brand orders between the retailer and brand created in [startAt]..[endAt], inclusive, that count as spend for
     * [querySource]: everything but canceled orders for the retailer, and only orders the brand has accepted for the
     * brand. Split orders are returned when created on or after [startAt]; the caller windows them by their original's
     * creation, or by their own when the original is not replicated.
     */
    fun findExclusivityCommitmentSpendCandidates(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        startAt: DateTime,
        endAt: DateTime,
        querySource: QuerySource,
    ): List<ExclusivityCommitmentSpendBrandOrderRow> {
        val excludedStates = when (querySource) {
            QuerySource.RETAILER -> listOf(BrandOrder.State.CANCELED)
            QuerySource.BRAND -> BrandOrderStateConstants.INVISIBLE_BRAND_ORDER_STATES
        }
        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.retailerToken, retailerToken)
            addEq(brandOrder.brandToken, brandToken)
            addNotIn(brandOrder.state, excludedStates)
            addOr(
                YawnRestrictions.and(
                    YawnRestrictions.isNull(brandOrder.originalBrandOrderToken),
                    YawnRestrictions.between(brandOrder.sourceCreatedAt, startAt, endAt),
                ),
                YawnRestrictions.and(
                    YawnRestrictions.isNotNull(brandOrder.originalBrandOrderToken),
                    YawnRestrictions.ge(brandOrder.sourceCreatedAt, startAt),
                ),
            )
            project(
                ExclusivityCommitmentSpendBrandOrderRowProjection.create(
                    token = brandOrder.token,
                    sourceCreatedAt = brandOrder.sourceCreatedAt,
                    retailerItemsTotalAfterItemLevelDiscountMinor = brandOrder.retailerItemsTotalAfterItemLevelDiscountMinor,
                    retailerBrandFundedOrderLevelDiscountsMinor = brandOrder.retailerBrandFundedOrderLevelDiscountsMinor,
                    retailerCurrency = brandOrder.retailerCurrency,
                    originalBrandOrderToken = brandOrder.originalBrandOrderToken,
                ),
            )
        }.list()
    }

    fun findSourceCreatedAtByTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): Map<Token<BRAND_ORDER>, DateTime> {
        if (brandOrderTokens.isEmpty()) return mapOf()

        return brandOrderTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
                addIn(brandOrder.token, chunk)
                project(YawnProjections.pair(brandOrder.token, brandOrder.sourceCreatedAt))
            }.list()
        }.toMap()
    }

    fun findProximityInsightRowsByTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): List<BrandOrderProximityInsightRow> {
        if (brandOrderTokens.isEmpty()) return listOf()

        return brandOrderTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
                addIn(brandOrder.token, chunk)
                project(
                    BrandOrderProximityInsightRowProjection.create(
                        brandToken = brandOrder.brandToken,
                        retailerToken = brandOrder.retailerToken,
                        state = brandOrder.state,
                        isElevateOrder = brandOrder.isElevateOrder,
                        isSampleOrder = brandOrder.isSampleOrder,
                        sourceCreatedAt = brandOrder.sourceCreatedAt,
                    ),
                )
            }.list()
        }
    }

    fun recentRetailerProductsOrders(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        maxResults: Int,
        orderedAfter: DateTime,
    ): Map<Token<PRODUCT>, DateTime> {
        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            val orderItem = join(brandOrder.orderItems)
            addEq(brandOrder.retailerToken, retailerToken)
            addGt(brandOrder.sourceCreatedAt, orderedAfter)
            addIn(brandOrder.state, PAST_BRAND_CONTACTED_STATES)
            project(
                BrandOrderProductTokenAndTimeProjection.create(
                    productToken = YawnProjections.groupBy(orderItem.productToken),
                    lastOrderAt = YawnProjections.max(brandOrder.sourceCreatedAt),
                ),
            )
        }
            .list()
            .sortedByDescending { it.lastOrderAt }
            .take(maxResults)
            .associateTo(mutableMapOf()) { it.productToken to it.lastOrderAt }
    }

    fun getLatestDeliveredInWindow(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
        deliveredAtStart: DateTime,
        deliveredAtEnd: DateTime,
    ): DbBrandOrder? {
        if (brandOrderTokens.isEmpty()) return null
        return session.createYawnCriteria(DbBrandOrderTable) { bo ->
            addIn(bo.token, brandOrderTokens)
            addGt(bo.deliveredAt, deliveredAtStart)
            addLt(bo.deliveredAt, deliveredAtEnd)
            orderDesc(bo.deliveredAt)
        }.maxResults(1).uniqueResult()
    }

    /**
     * Whether the retailer already has a non-sample, uncanceled brand order with this brand that belongs to a
     * processing order.
     *
     * Reproduces the predicate behind the monolith's `OrderQueries.retailerBrandsFirstOrderedAt` exactly —
     * `Order.state == PROCESSING`, `BrandOrder.state != CANCELED` and `isSampleOrder != true` — because that is
     * what `RealReturnEligibilityService` derives `isFirstOrderForBrand` from.
     *
     * [firstSuccessfulBrandOrderCreatedAt] answers a similar-looking question and MUST NOT be substituted here: it
     * filters on `state != CANCELED` alone, so it reports a prior order for sample-only retailers and for orders
     * that never reached `PROCESSING`, where the monolith reports none.
     */
    fun hasProcessingNonSampleOrderWithBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
            val order = join(brandOrder.order)
            addEq(brandOrder.retailerToken, retailerToken)
            addEq(brandOrder.brandToken, brandToken)
            addNotEq(brandOrder.state, BrandOrder.State.CANCELED)
            addNotEq(brandOrder.isSampleOrder, true)
            addEq(order.state, Order.State.PROCESSING)
        }.exists()
    }

    fun firstSuccessfulBrandOrderCreatedAt(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DateTime? {
        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.retailerToken, retailerToken)
            addEq(brandOrder.brandToken, brandToken)
            addNotEq(brandOrder.state, BrandOrder.State.CANCELED)
            orderAsc(brandOrder.sourceCreatedAt)
            project(brandOrder.sourceCreatedAt)
        }.first()
    }

    /**
     * Counts brand orders for a retailer that shipped across a border.
     *
     * Mirrors the monolith `countInternationalBrandOrdersForRetailer`, which aliases the shipping and ship-from
     * address tables purely to compare their countries. Layout replicates both countries onto the row, so no joins
     * are needed. Rows replicated before those columns existed read null and are skipped, which is why this query
     * is only trustworthy once the republish backfill has run.
     *
     * [retailerDomesticCountries] treats a group of countries as one domestic market — the monolith passes the EU
     * member countries when the retailer is itself in the EU, so intra-EU shipments are not counted as international.
     */
    fun countInternationalBrandOrdersForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerDomesticCountries: Set<Country> = setOf(),
    ): Long {
        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.retailerToken, retailerToken)
            addIsNotNull(brandOrder.shipFromCountry)
            add(YawnRestrictions.ne(brandOrder.shippingAddressCountry, brandOrder.shipFromCountry))
            if (retailerDomesticCountries.isNotEmpty()) {
                addNotIn(brandOrder.shipFromCountry, retailerDomesticCountries)
            }
            project(YawnProjections.rowCount())
        }.uniqueResult() ?: 0L
    }

    fun retailerHasOverdueBrandOrders(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.retailerToken, retailerToken)
            addNotIn(brandOrder.state, CANCELED_OR_BACKORDERED_STATES)
            addEq(brandOrder.invoiceState, Invoice.State.OVERDUE)
        }.exists()
    }
}
