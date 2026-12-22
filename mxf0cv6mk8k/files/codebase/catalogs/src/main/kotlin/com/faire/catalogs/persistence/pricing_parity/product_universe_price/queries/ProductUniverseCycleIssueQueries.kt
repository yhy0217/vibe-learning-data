package com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTableDef
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

/** Reads product universe price issues for the brand pricing issue cycle admin list. */
@TagProductArea(ProductArea.PRICING_PARITY)
object ProductUniverseCycleIssueQueries {
    /**
     * The brand's price issues matching [filter]. Newest capture first, so [maxResults] drops the oldest rows.
     */
    fun findCycleIssueRowsByBrandToken(
        session: ReadSession,
        filter: CycleIssueRowFilter,
        maxResults: Int,
    ): List<CycleIssueRow> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addCycleIssueRowFilter(this, prices, filter)
            orderDesc(prices.capturedAt)
            orderDesc(prices.token)
            project(
                ProductUniverseCycleIssueQueries_CycleIssueRowProjection.create(
                    token = prices.token,
                    productToken = prices.productToken,
                    productOptionToken = prices.productOptionToken,
                    source = prices.source,
                    issueType = prices.issueType,
                    isEgregious = prices.isEgregious,
                    status = prices.status,
                    reviewStatus = prices.reviewStatus,
                    capturedAt = prices.capturedAt,
                    readyForActionsAt = prices.readyForActionsAt,
                    statusChangedAt = prices.statusChangedAt,
                ),
            )
        }.maxResults(maxResults).list()
    }

    /** How many of the brand's price issues matching [filter] are in each status, counted in SQL. */
    fun countCycleIssuesByStatus(
        session: ReadSession,
        filter: CycleIssueRowFilter,
    ): Map<ProductUniverseProductOptionPriceStatus, Long> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addCycleIssueRowFilter(this, prices, filter)
            project(
                ProductUniverseCycleIssueQueries_StatusCountProjection.create(
                    status = YawnProjections.groupBy(prices.status),
                    count = YawnProjections.count(prices.id),
                ),
            )
        }.list().associate { it.status to it.count }
    }

    internal fun <SOURCE : Any, SCOPE : YawnQueryScopeWithWhere<SOURCE, *>> addCycleIssueRowFilter(
        scope: SCOPE,
        prices: DbCatalogProductUniverseProductOptionPriceTableDef<SOURCE>,
        filter: CycleIssueRowFilter,
    ) {
        scope.addEq(prices.brandToken, filter.brandToken)
        scope.addEq(prices.issueType, filter.issueType)
        when (filter.isAmazonSource) {
            null -> {}
            true -> scope.addEq(prices.source, ProductUniverseProductOptionPriceSource.AMAZON)
            false -> scope.addNotEq(prices.source, ProductUniverseProductOptionPriceSource.AMAZON)
        }
        if (filter.isEgregious) {
            scope.addEq(prices.isEgregious, true)
        } else {
            scope.addOr(
                YawnRestrictions.isNull(prices.isEgregious),
                YawnRestrictions.eq(prices.isEgregious, false),
            )
        }
        if (filter.capturedAtOnOrAfter != null) {
            scope.addGe(prices.capturedAt, filter.capturedAtOnOrAfter)
        }
        if (filter.capturedAtOnOrBefore != null) {
            scope.addLe(prices.capturedAt, filter.capturedAtOnOrBefore)
        }
        if (filter.readyForActionsAtOnOrAfter != null) {
            scope.addGe(prices.readyForActionsAt, filter.readyForActionsAtOnOrAfter)
        }
        if (filter.readyForActionsAtOnOrBefore != null) {
            scope.addLe(prices.readyForActionsAt, filter.readyForActionsAtOnOrBefore)
        }
    }

    /**
     * The brand's price issues of [issueType] whose capturedAt and readyForActionsAt are in the given inclusive
     * bounds; an unset bound is not applied. [isAmazonSource] null allows any source, and a null isEgregious counts
     * as not egregious.
     */
    data class CycleIssueRowFilter(
        val brandToken: Token<BRAND>,
        val issueType: ProductUniverseProductOptionPriceIssueType,
        val isAmazonSource: Boolean?,
        val isEgregious: Boolean,
        val capturedAtOnOrAfter: DateTime?,
        val capturedAtOnOrBefore: DateTime?,
        val readyForActionsAtOnOrAfter: DateTime?,
        val readyForActionsAtOnOrBefore: DateTime?,
    )

    @YawnProjection
    internal data class StatusCount(
        val status: ProductUniverseProductOptionPriceStatus,
        val count: Long,
    )

    @YawnProjection
    data class CycleIssueRow(
        val token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val source: ProductUniverseProductOptionPriceSource,
        val issueType: ProductUniverseProductOptionPriceIssueType,
        val isEgregious: Boolean?,
        val status: ProductUniverseProductOptionPriceStatus,
        val reviewStatus: ProductUniverseProductOptionPriceReviewStatus?,
        val capturedAt: DateTime,
        val readyForActionsAt: DateTime?,
        val statusChangedAt: DateTime?,
    )
}
