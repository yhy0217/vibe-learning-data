package com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTableDefType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MispricingIssueSortOrder
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenIdQueriesImpl
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.pagination.PaginationResult
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private const val BRAND_IN_CHUNK_SIZE = 500

@TagProductArea(ProductArea.PRICING_PARITY)
object ProductUniverseProductOptionPriceQueries :
    EntityWithTokenIdQueriesImpl<DbCatalogProductUniverseProductOptionPrice, PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(
        DbCatalogProductUniverseProductOptionPrice::class.java,
    ) {

    fun existsByProductOptionTokenAndCanonicalCrawlToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, productOptionToken)
            addEq(prices.canonicalCrawlToken, canonicalCrawlToken)
        }.rowCount() > 0L
    }

    /**
     * Returns which of the given (product option, canonical crawl token) pairs already have a row, in one of
     * [statuses] when given, checked in a few chunked queries instead of one query per pair.
     */
    fun findExistingProductOptionAndCanonicalCrawlTokens(
        session: ReadSession,
        productOptionAndCanonicalCrawlTokens: Collection<Pair<Token<PRODUCT_OPTION>, String>>,
        statuses: Set<ProductUniverseProductOptionPriceStatus>? = null,
    ): Set<Pair<Token<PRODUCT_OPTION>, String>> {
        val requested = productOptionAndCanonicalCrawlTokens.toSet()
        return requested.chunked(maxNumberOfElementsPerInClause()).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                if (statuses != null) addIn(prices.status, statuses)
                addOr(
                    *chunk.map { (productOptionToken, canonicalCrawlToken) ->
                        YawnRestrictions.and(
                            YawnRestrictions.eq(prices.productOptionToken, productOptionToken),
                            YawnRestrictions.eq(prices.canonicalCrawlToken, canonicalCrawlToken),
                        )
                    }.toTypedArray(),
                )
                project(YawnProjections.pair(prices.productOptionToken, prices.canonicalCrawlToken))
            }.list().mapNotNull { (productOptionToken, canonicalCrawlToken) ->
                canonicalCrawlToken?.let { productOptionToken to it }
            }
        }
    }

    fun findByProductOptionTokenAndCanonicalCrawlToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
    ): DbCatalogProductUniverseProductOptionPrice? {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, productOptionToken)
            addEq(prices.canonicalCrawlToken, canonicalCrawlToken)
        }.uniqueResult()
    }

    fun findByProductOptionTokenAndStatuses(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        if (statuses.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
            addEq(table.productOptionToken, productOptionToken)
            addIn(table.status, statuses)
        }.list()
    }

    fun existsByProductOptionTokenAndStatuses(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
    ): Boolean {
        if (statuses.isEmpty()) return false
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, productOptionToken)
            addIn(prices.status, statuses)
        }.exists()
    }

    fun findStampedEgregiousResolvedByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, productOptionToken)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.RESOLVED)
            addEq(prices.isEgregious, true)
            addIsNotNull(prices.readyForActionsAt)
        }.list()
    }

    fun findByProductOptionTokenCanonicalCrawlAndStatus(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
        status: ProductUniverseProductOptionPriceStatus,
    ): DbCatalogProductUniverseProductOptionPrice? {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
            addEq(table.productOptionToken, productOptionToken)
            addEq(table.canonicalCrawlToken, canonicalCrawlToken)
            addEq(table.status, status)
        }.uniqueResult()
    }

    /**
     * Option tokens that have at least one issue row for [brandToken] with `captured_at >= capturedAtCutoff`.
     * When [statuses] is empty, rows of any status match; otherwise only rows whose status is in [statuses].
     */
    fun findProductOptionTokensWithIssuesInLookback(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
    ): Set<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addGe(prices.capturedAt, capturedAtCutoff)
            if (statuses.isNotEmpty()) {
                addIn(prices.status, statuses)
            }
            project(prices.productOptionToken)
        }.set()
    }

    /**
     * Tokens of aged-out non-egregious PENDING rows to mark STALE, oldest first, capped at [maxResults].
     */
    fun findStaleCandidateTokens(
        session: ReadSession,
        capturedAtCutoff: DateTime,
        maxResults: Int,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        if (maxResults <= 0) return listOf()
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addOr(
                YawnRestrictions.isNull(prices.isEgregious),
                YawnRestrictions.eq(prices.isEgregious, false),
            )
            addIsNull(prices.readyForActionsAt)
            addLt(prices.capturedAt, capturedAtCutoff)
            orderAsc(prices.capturedAt)
            project(prices.token)
        }.maxResults(maxResults).list()
    }

    fun findPendingByBrandAndTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productUniverseProductOptionPriceTokens: Collection<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        if (productUniverseProductOptionPriceTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addIn(prices.token, productUniverseProductOptionPriceTokens.toSet())
        }.list()
    }

    /**
     * Invokes [action] once per page of egregious PENDING [issueType] price tokens for [brandToken],
     * ordered by token, with no captured-at lookback cutoff. Pagination is offset-based on
     * `status = PENDING`, so callers must not transition rows out of PENDING while paging; appeal-all
     * collects every page before changing any row. [action] may be invoked with an empty page.
     */
    fun doPaginatedEgregiousPendingTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueType: ProductUniverseProductOptionPriceIssueType,
        pageSize: Int,
        action: (List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>) -> Unit,
    ) {
        session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addEq(prices.issueType, issueType)
            addEq(prices.isEgregious, true)
            project(prices.token)
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.asc(token) },
            ),
        ) { page ->
            action(page)
        }
    }

    fun countPendingByBrandAndTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productUniverseProductOptionPriceTokens: Collection<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Long {
        if (productUniverseProductOptionPriceTokens.isEmpty()) return 0L
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addIn(prices.token, productUniverseProductOptionPriceTokens.toSet())
        }.rowCount()
    }

    fun countByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
    ): Long = byBrandAndStatusesCriteria(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        statuses = DEFAULT_BRAND_FACING_MISPRICING_ISSUE_STATUSES,
    ).rowCount()

    fun countPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = byBrandAndStatusesCriteria(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        statuses = listOf(ProductUniverseProductOptionPriceStatus.PENDING),
        issueType = issueType,
        currency = currency,
    ).rowCount()

    fun findEgregiousPendingStampRows(
        session: ReadSession,
        brandToken: Token<BRAND>?,
        issueScope: MsrpEnforcementIssueScope?,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): List<EgregiousPendingStampRow> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addEq(prices.isEgregious, true)
            if (brandToken != null) {
                addEq(prices.brandToken, brandToken)
            }
            addIssueScopeRestriction(prices, issueScope)
            addIssueTypeRestriction(prices, issueType)
            addCurrencyRestriction(prices, currency)
            project(
                ProductUniverseProductOptionPriceQueries_EgregiousPendingStampRowProjection.create(
                    brandToken = prices.brandToken,
                    productToken = prices.productToken,
                    productOptionToken = prices.productOptionToken,
                    readyForActionsAt = prices.readyForActionsAt,
                    capturedAt = prices.capturedAt,
                ),
            )
        }.list()
    }

    fun findEgregiousPendingStampRowsInOpenCycleScope(
        session: ReadSession,
        capturedAtCutoff: DateTime,
        openCycleWindowStartsByBrandToken: Map<Token<BRAND>, DateTime>,
    ): List<EgregiousPendingStampRow> {
        val issueScopesByBrandToken = openCycleWindowStartsByBrandToken.mapValues { (_, windowStart) ->
            MsrpEnforcementIssueScope(capturedAtCutoff = capturedAtCutoff, openCycleWindowStart = windowStart)
        }
        val brandTokensByWindowStart = openCycleWindowStartsByBrandToken.keys.sortedBy {
            openCycleWindowStartsByBrandToken.getValue(it)
        }
        return brandTokensByWindowStart.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                addIn(prices.brandToken, chunk)
                addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
                addEq(prices.isEgregious, true)
                addIssueScopeRestriction(prices, issueScopesByBrandToken.getValue(chunk.first()))
                project(
                    ProductUniverseProductOptionPriceQueries_EgregiousPendingStampRowProjection.create(
                        brandToken = prices.brandToken,
                        productToken = prices.productToken,
                        productOptionToken = prices.productOptionToken,
                        readyForActionsAt = prices.readyForActionsAt,
                        capturedAt = prices.capturedAt,
                    ),
                )
            }.list().filter { row ->
                issueScopesByBrandToken.getValue(row.brandToken).includes(row.capturedAt, row.readyForActionsAt)
            }
        }
    }

    /**
     * Rows that are candidates for post-deadline downranking: egregious, stamped at or before
     * [readyForActionsPastDeadlineCutoff], and in a [MsrpDownrankEligibilityResolver.DOWNRANK_CANDIDATE_STATUSES]
     * status. This only narrows the DB scan; each row's deadline and the appeal-timing check are
     * applied by [MsrpDownrankEligibilityResolver]. Optionally restricted to [brandTokens]; a null
     * value scans all brands, an empty collection matches nothing.
     */
    fun findDownrankCandidateRows(
        session: ReadSession,
        readyForActionsPastDeadlineCutoff: DateTime,
        brandTokens: Collection<Token<BRAND>>? = null,
    ): List<DownrankCandidateRow> {
        if (brandTokens != null && brandTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.isEgregious, true)
            addIn(prices.status, MsrpDownrankEligibilityResolver.DOWNRANK_CANDIDATE_STATUSES.toList())
            addLe(prices.readyForActionsAt, readyForActionsPastDeadlineCutoff)
            if (brandTokens != null) {
                addIn(prices.brandToken, brandTokens.toList())
            }
            project(
                ProductUniverseProductOptionPriceQueries_DownrankCandidateRowProjection.create(
                    brandToken = prices.brandToken,
                    productToken = prices.productToken,
                    productOptionToken = prices.productOptionToken,
                    priceToken = prices.token,
                    status = prices.status,
                    readyForActionsAt = prices.readyForActionsAt,
                ),
            )
        }.list()
    }

    fun countNonEgregiousPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEq(prices.brandToken, brandToken)
        addGe(prices.capturedAt, capturedAtCutoff)
        addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
        // TODO: once legacy null `isEgregious` rows are backfilled to false, simplify this to `isEgregious = false`.
        addOr(
            YawnRestrictions.isNull(prices.isEgregious),
            YawnRestrictions.eq(prices.isEgregious, false),
        )
        addIssueTypeRestriction(prices, issueType)
        addCurrencyRestriction(prices, currency)
    }.rowCount()

    fun countNonEgregiousPendingProductsByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEq(prices.brandToken, brandToken)
        addGe(prices.capturedAt, capturedAtCutoff)
        addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
        addOr(
            YawnRestrictions.isNull(prices.isEgregious),
            YawnRestrictions.eq(prices.isEgregious, false),
        )
    }.countDistinct { productToken }

    fun countReviewRequiredByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = byBrandAndStatusesCriteria(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        statuses = listOf(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED),
        issueType = issueType,
        currency = currency,
    ).rowCount()

    fun countAppealedByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEq(prices.brandToken, brandToken)
        addEq(prices.status, ProductUniverseProductOptionPriceStatus.APPEALED)
        addIssueTypeRestriction(prices, issueType)
        addCurrencyRestriction(prices, currency)
    }.rowCount()

    fun countEgregiousPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime?,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEgregiousPending(prices, brandToken, capturedAtCutoff)
        addIssueTypeRestriction(prices, issueType)
        addCurrencyRestriction(prices, currency)
    }.rowCount()

    fun countEgregiousPendingProductsByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueScope: MsrpEnforcementIssueScope?,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEgregiousPending(prices, brandToken, capturedAtCutoff = null)
        addIssueScopeRestriction(prices, issueScope)
        addIssueTypeRestriction(prices, issueType)
        addCurrencyRestriction(prices, currency)
    }.countDistinct { productToken }

    fun forEachEgregiousPendingOverpricedIssuePage(
        session: ReadSession,
        brandToken: Token<BRAND>,
        currency: CurrencyUnit?,
        pageSize: Int,
        action: (List<PendingIssueProduct>) -> Unit,
    ) {
        session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEgregiousPending(prices, brandToken, capturedAtCutoff = null)
            addIssueTypeRestriction(prices, ProductUniverseProductOptionPriceIssueType.OVERPRICED)
            addCurrencyRestriction(prices, currency)
            project(
                ProductUniverseProductOptionPriceQueries_PendingIssueProductProjection.create(
                    issueToken = prices.token,
                    productToken = prices.productToken,
                    reopenedAt = prices.reopenedAt,
                ),
            )
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf({ YawnQueryOrder.asc(productToken) }, { YawnQueryOrder.asc(token) }),
            action = action,
        )
    }

    @YawnProjection
    data class PendingIssueProduct(
        val issueToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val productToken: Token<PRODUCT>,
        val reopenedAt: DateTime?,
    )

    /**
     * Counts the subset of [countEgregiousPendingProductsByBrandToken] that the brand had already
     * brought into conformance before the price moved back out, so the result is always less than or
     * equal to that count and the two can be compared in brand-facing copy.
     */
    fun countEgregiousPendingReopenedProductsByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueScope: MsrpEnforcementIssueScope,
    ): Long = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEgregiousPending(prices, brandToken, capturedAtCutoff = null)
        addIssueScopeRestriction(prices, issueScope)
        addIsNotNull(prices.reopenedAt)
    }.countDistinct { productToken }

    fun countAppealedByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
    ): Long = countByBrandTokenAndStatus(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        status = ProductUniverseProductOptionPriceStatus.APPEALED,
    )

    fun findEgregiousPendingByBrandTokenWithoutReadyForActionsAt(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
    ): List<DbCatalogProductUniverseProductOptionPrice> = session.createYawnCriteria(
        DbCatalogProductUniverseProductOptionPriceTable,
    ) { prices ->
        addEgregiousPending(prices, brandToken, capturedAtCutoff)
        addIsNull(prices.readyForActionsAt)
    }.list()

    fun existsStampedPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueScope: MsrpEnforcementIssueScope,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addIssueScopeRestriction(prices, issueScope)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addIsNotNull(prices.readyForActionsAt)
        }.exists()
    }

    fun findMinReadyForActionsAtAmongPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime?,
        readyForActionsAtFrom: DateTime? = null,
    ): DateTime? {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            if (capturedAtCutoff != null) {
                addGe(prices.capturedAt, capturedAtCutoff)
            }
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            addIsNotNull(prices.readyForActionsAt)
            if (readyForActionsAtFrom != null) {
                addGe(prices.readyForActionsAt, readyForActionsAtFrom)
            }
        }.list()
            .mapNotNull { it.readyForActionsAt }
            .minOrNull()
    }

    fun findDistinctPendingReadyForActionsAtByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        capturedAtCutoff: DateTime?,
    ): Map<Token<BRAND>, List<DateTime>> {
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                addIn(prices.brandToken, chunk)
                if (capturedAtCutoff != null) {
                    addGe(prices.capturedAt, capturedAtCutoff)
                }
                addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
                val nonNullReadyForActionsAt = addIsNotNull(prices.readyForActionsAt)
                project(
                    ProductUniverseProductOptionPriceQueries_BrandReadyForActionsAtProjection.create(
                        brandToken = YawnProjections.groupBy(prices.brandToken),
                        readyForActionsAt = YawnProjections.groupBy(nonNullReadyForActionsAt),
                    ),
                )
            }.list()
        }.groupBy(keySelector = { it.brandToken }, valueTransform = { it.readyForActionsAt })
    }

    /**
     * Distinct [ProductUniverseProductOptionPriceSource]s across a brand's PENDING rows within [issueScope].
     * Used to stamp the enforcement email payload with the brand's source.
     */
    fun findDistinctPendingSourcesByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueScope: MsrpEnforcementIssueScope,
    ): Set<ProductUniverseProductOptionPriceSource> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addIssueScopeRestriction(prices, issueScope)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            project(prices.source)
        }.set()
    }

    /**
     * Distinct product tokens with mispricing rows, paginated entirely in the database.
     *
     * Each product is returned at most once, ordered by its highest-priority issue — the `MIN` of
     * [MispricingIssueSortOrder]'s status+egregious priority (e.g. egregious-pending before
     * non-egregious-pending before appealed before resolved …). Products tie inside a priority
     * bucket are ordered by `MAX(ranking_score) DESC`, tiebroken by `product_token ASC` for stable
     * pagination.
     */
    @Suppress("DoNotUseNativeQueries")
    fun listDistinctProductTokensByBrandStatusesPaginated(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
        pageNumber: Int,
        pageSize: Int,
        egregiousQueryMode: MispricingEgregiousQueryMode = MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW,
        issueType: ProductUniverseProductOptionPriceIssueType,
        currency: CurrencyUnit? = null,
    ): PaginationResult<Token<PRODUCT>> {
        val page = Page(PageNumber.oneIndexed(pageNumber), pageSize)
        if (statuses.isEmpty()) return PaginationResult(totalResults = 0L, results = listOf(), page = page)

        val totalResults = byBrandAndStatusesCriteria(
            session = session,
            brandToken = brandToken,
            capturedAtCutoff = capturedAtCutoff,
            statuses = statuses,
            egregiousQueryMode = egregiousQueryMode,
            issueType = issueType,
            currency = currency,
        ).countDistinct { productToken }
        if (totalResults == 0L) {
            return PaginationResult(totalResults = 0L, results = listOf(), page = page)
        }

        /** Native SQL because Yawn's `YawnQueryOrder` accepts a `ColumnDef` only — it has no
         * overload for ordering by an aggregate expression — so
         * `ORDER BY MIN(<status/egregious priority CASE>), MAX(ranking_score) DESC` over a
         * `GROUP BY product_token` cannot be expressed via the Yawn pagination helpers.
         * The Yawn-only alternatives either drop the ranking ordering or move the sort/slice to
         * Kotlin (defeating DB-side pagination); native SQL keeps the page bounded server-side.
         */
        val egregiousFilterSql = egregiousQueryMode.toSqlFilter()
        val currencyFilterSql = if (currency != null) "AND currency = :currency" else ""
        val sql = """
            SELECT product_token
            FROM product_universe_product_option_prices
            WHERE brand_token = :brandToken
              AND status IN (:statuses)
              AND issue_type = :issueType
              AND ${egregiousFilterSql.whereClause}
              $currencyFilterSql
            GROUP BY product_token
            ORDER BY MIN(${MispricingIssueSortOrder.SQL_PRIORITY_CASE}) ASC, MAX(ranking_score) DESC, product_token ASC
            LIMIT :pageSize OFFSET :offset
        """.trimIndent()

        val query = session.hibernateSession()
            .createNativeQuery(sql)
            .setParameter("brandToken", brandToken.id)
            .setParameterList("statuses", statuses.map { it.name })
            .setParameter("issueType", issueType.name)
            .setParameter("pageSize", pageSize)
            .setParameter("offset", page.computeOffset())
        if (egregiousFilterSql.usesCapturedAtCutoff) {
            query.setParameter("capturedAtCutoff", capturedAtCutoff)
        }
        if (currency != null) {
            query.setParameter("currency", currency.code)
        }
        val rows = query.resultList

        val productTokens = rows.mapNotNull { (it as? String)?.toToken<PRODUCT>() }

        return PaginationResult(
            totalResults = totalResults,
            results = productTokens,
            page = page,
        )
    }

    fun findByBrandTokenAndProductTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
        productTokens: Collection<Token<PRODUCT>>,
        egregiousQueryMode: MispricingEgregiousQueryMode = MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW,
        issueType: ProductUniverseProductOptionPriceIssueType,
        currency: CurrencyUnit? = null,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        if (productTokens.isEmpty()) return listOf()
        return findLatestRowPerOption(
            session = session,
            brandToken = brandToken,
            capturedAtCutoff = capturedAtCutoff,
            statuses = statuses,
            productTokens = productTokens,
            egregiousQueryMode = egregiousQueryMode,
            issueType = issueType,
            currency = currency,
        ).sortedWith(MispricingIssueSortOrder.rowComparator)
    }

    fun findLatestStatusRowPerOptionByBrandStatuses(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
        egregiousQueryMode: MispricingEgregiousQueryMode,
        issueType: ProductUniverseProductOptionPriceIssueType?,
        currency: CurrencyUnit? = null,
    ): List<MispricingIssueStatusRow> {
        if (statuses.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addIn(prices.status, statuses.toList())
            addIssueTypeRestriction(prices, issueType)
            addCurrencyRestriction(prices, currency)
            addEgregiousQueryModeRestriction(prices, capturedAtCutoff, egregiousQueryMode)
            project(
                ProductUniverseProductOptionPriceQueries_MispricingIssueStatusRowProjection.create(
                    productOptionToken = prices.productOptionToken,
                    productToken = prices.productToken,
                    status = prices.status,
                    isEgregious = prices.isEgregious,
                    capturedAt = prices.capturedAt,
                    statusChangedAt = prices.statusChangedAt,
                ),
            )
        }.list().latestRowPerOption(
            egregiousQueryMode = egregiousQueryMode,
            optionToken = { it.productOptionToken },
            isEgregious = { it.isEgregious },
            capturedAt = { it.capturedAt },
        )
    }

    fun countByBrandTokenAndStatus(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
    ): Long = byBrandAndStatusesCriteria(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        statuses = listOf(status),
    ).rowCount()

    @YawnProjection
    internal data class BrandStatusCount(
        val brandToken: Token<BRAND>,
        val status: ProductUniverseProductOptionPriceStatus,
        val count: Long,
    )

    @YawnProjection
    data class DownrankCandidateRow(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val status: ProductUniverseProductOptionPriceStatus,
        val readyForActionsAt: DateTime?,
    )

    @YawnProjection
    data class MispricingIssueStatusRow(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val status: ProductUniverseProductOptionPriceStatus,
        val isEgregious: Boolean?,
        val capturedAt: DateTime,
        val statusChangedAt: DateTime?,
    )

    @YawnProjection
    data class EgregiousPendingStampRow(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val readyForActionsAt: DateTime?,
        val capturedAt: DateTime,
    )

    @YawnProjection
    internal data class BrandReadyForActionsAt(
        val brandToken: Token<BRAND>,
        val readyForActionsAt: DateTime,
    )

    /**
     * For each ([brandToken], [status]) pair with at least one row matching ([capturedAt] >= [capturedAtCutoff]),
     * returns the row count. Brands or statuses without matches are omitted from the result. Chunks the brand-token
     * IN list at [BRAND_IN_CHUNK_SIZE] to keep CockroachDB plans predictable.
     */
    fun countByBrandTokensAndStatusesGrouped(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
    ): Map<Token<BRAND>, Map<ProductUniverseProductOptionPriceStatus, Long>> {
        if (brandTokens.isEmpty() || statuses.isEmpty()) return mapOf()
        val statusList = statuses.toList()
        val result = mutableMapOf<Token<BRAND>, MutableMap<ProductUniverseProductOptionPriceStatus, Long>>()
        brandTokens.chunked(BRAND_IN_CHUNK_SIZE).forEach { chunk ->
            val rows = session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                addIn(prices.brandToken, chunk)
                addGe(prices.capturedAt, capturedAtCutoff)
                addIn(prices.status, statusList)
                addIssueTypeRestriction(prices, issueType)
                project(
                    ProductUniverseProductOptionPriceQueries_BrandStatusCountProjection.create(
                        brandToken = YawnProjections.groupBy(prices.brandToken),
                        status = YawnProjections.groupBy(prices.status),
                        count = YawnProjections.count(prices.id),
                    ),
                )
            }.list()
            for (row in rows) {
                result.getOrPut(row.brandToken) { mutableMapOf() }[row.status] = row.count
            }
        }
        return result
    }

    fun findBrandTokensWithPendingPricesSince(
        session: ReadSession,
        capturedAtCutoff: DateTime?,
        isEgregious: Boolean? = null,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
            if (capturedAtCutoff != null) {
                addGe(prices.capturedAt, capturedAtCutoff)
            }
            when (isEgregious) {
                null -> {}
                true -> addEq(prices.isEgregious, true)
                false -> addOr(
                    YawnRestrictions.isNull(prices.isEgregious),
                    YawnRestrictions.eq(prices.isEgregious, false),
                )
            }
            addIssueTypeRestriction(prices, issueType)
            project(prices.brandToken)
        }.set()
    }

    fun findBrandTokensUpdatedOnOrAfter(
        session: ReadSession,
        updatedAtOnOrAfter: DateTime,
        pageSize: Int,
    ): List<Token<BRAND>> {
        val brandTokens = linkedSetOf<Token<BRAND>>()
        session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addGe(prices.updatedAt, updatedAtOnOrAfter)
            project(prices.brandToken)
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.asc(updatedAt) },
                { YawnQueryOrder.asc(brandToken) },
                { YawnQueryOrder.asc(token) },
            ),
        ) { page ->
            brandTokens.addAll(page)
        }
        return brandTokens.toList()
    }

    fun findIssueRowsByBrandTokenAndCapturedAtRange(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtOnOrAfter: DateTime?,
        capturedAtOnOrBefore: DateTime?,
        pageSize: Int,
    ): List<MispricingIssueRow> {
        val results = mutableListOf<MispricingIssueRow>()
        session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            if (capturedAtOnOrAfter != null) {
                addGe(prices.capturedAt, capturedAtOnOrAfter)
            }
            if (capturedAtOnOrBefore != null) {
                addLe(prices.capturedAt, capturedAtOnOrBefore)
            }
            project(
                ProductUniverseProductOptionPriceQueries_MispricingIssueRowProjection.create(
                    productToken = prices.productToken,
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
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.desc(capturedAt) },
                { YawnQueryOrder.desc(token) },
            ),
        ) { page ->
            results.addAll(page)
        }
        return results
    }

    @YawnProjection
    data class MispricingIssueRow(
        val productToken: Token<PRODUCT>,
        val source: ProductUniverseProductOptionPriceSource,
        val issueType: ProductUniverseProductOptionPriceIssueType,
        val isEgregious: Boolean?,
        val status: ProductUniverseProductOptionPriceStatus,
        val reviewStatus: ProductUniverseProductOptionPriceReviewStatus?,
        val capturedAt: DateTime,
        val readyForActionsAt: DateTime?,
        val statusChangedAt: DateTime?,
    )

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        pageNumber: Int,
        pageSize: Int,
        issueType: ProductUniverseProductOptionPriceIssueType,
    ): QueryResultWithTotalCount<DbCatalogProductUniverseProductOptionPrice> {
        return byBrandAndStatusesCriteria(
            session = session,
            brandToken = brandToken,
            capturedAtCutoff = capturedAtCutoff,
            statuses = DEFAULT_BRAND_FACING_MISPRICING_ISSUE_STATUSES,
            issueType = issueType,
        ).listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf(
                { YawnQueryOrder.asc(status) },
                { YawnQueryOrder.asc(productToken) },
                { YawnQueryOrder.asc(token) },
            ),
            uniqueColumn = { token },
        )
    }

    fun findByBrandAndTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productUniverseProductOptionPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        if (productUniverseProductOptionPriceTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addIn(prices.token, productUniverseProductOptionPriceTokens.toSet())
        }.list()
    }

    fun findOpenIssueTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueType: ProductUniverseProductOptionPriceIssueType,
        pageSize: Int,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        val tokens = mutableListOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brandToken)
            addEq(prices.issueType, issueType)
            addIn(
                prices.status,
                listOf(
                    ProductUniverseProductOptionPriceStatus.PENDING,
                    ProductUniverseProductOptionPriceStatus.APPEALED,
                ),
            )
            project(prices.token)
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.asc(token) },
            ),
        ) { page ->
            tokens.addAll(page)
        }
        return tokens
    }

    fun filterForBrandTokensWithUnqueuedReviewRequiredPrices(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addIn(prices.brandToken, brandTokens)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            addIsNull(prices.reviewStatus)
            project(prices.brandToken)
        }.set()
    }

    /**
     * Returns product option tokens that still have at least one REVIEW_REQUIRED price row that
     * has not been queued for review yet (i.e. [DbCatalogProductUniverseProductOptionPrice.reviewStatus]
     * is `null`).
     */
    fun findProductOptionsWithUnqueuedPricesRequiringReview(
        session: ReadSession,
        maxProductOptions: Int,
    ): List<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            addIsNull(prices.reviewStatus)
            project(YawnProjections.groupBy(prices.productOptionToken))
        }.maxResults(maxProductOptions).list()
    }

    /**
     * Returns the rows in [priceTokens] whose [ProductUniverseProductOptionPriceStatus] is still
     * `REVIEW_REQUIRED`. Empty input short-circuits to an empty list.
     */
    fun findReviewRequiredPricesByTokens(
        session: ReadSession,
        priceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        if (priceTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addIn(prices.token, priceTokens)
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        }.list()
    }

    /**
     * Returns unqueued REVIEW_REQUIRED price rows for the given [productOptionTokens], grouped by
     * product option token. A row is considered unqueued when
     * [DbCatalogProductUniverseProductOptionPrice.reviewStatus] is `null`.
     */
    fun findUnqueuedPricesRequiringReviewByProductOptions(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<DbCatalogProductUniverseProductOptionPrice>> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            addIn(prices.productOptionToken, productOptionTokens)
            addIsNull(prices.reviewStatus)
        }.list().groupBy { it.productOptionToken }
    }

    private fun findLatestRowPerOption(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>,
        productTokens: Collection<Token<PRODUCT>>,
        egregiousQueryMode: MispricingEgregiousQueryMode,
        issueType: ProductUniverseProductOptionPriceIssueType,
        currency: CurrencyUnit?,
    ): List<DbCatalogProductUniverseProductOptionPrice> = byBrandAndStatusesCriteria(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = capturedAtCutoff,
        statuses = statuses,
        productTokens = productTokens,
        egregiousQueryMode = egregiousQueryMode,
        issueType = issueType,
        currency = currency,
    ).list().latestRowPerOption(
        egregiousQueryMode = egregiousQueryMode,
        optionToken = { it.productOptionToken },
        isEgregious = { it.isEgregious },
        capturedAt = { it.capturedAt },
    )

    private fun <R> List<R>.latestRowPerOption(
        egregiousQueryMode: MispricingEgregiousQueryMode,
        optionToken: (R) -> Token<PRODUCT_OPTION>,
        isEgregious: (R) -> Boolean?,
        capturedAt: (R) -> DateTime,
    ): List<R> = groupBy(optionToken).values.map { rows ->
        when (egregiousQueryMode) {
            MispricingEgregiousQueryMode.BOTH_WITH_EGREGIOUS_WITHOUT_WINDOW ->
                rows.maxWith(compareBy<R> { isEgregious(it) == true }.thenBy(capturedAt))
            MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW,
            MispricingEgregiousQueryMode.NON_EGREGIOUS_WITHIN_WINDOW,
            MispricingEgregiousQueryMode.EGREGIOUS_WITHOUT_WINDOW,
            -> rows.maxBy(capturedAt)
        }
    }

    private fun byBrandAndStatusesCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime,
        statuses: Collection<ProductUniverseProductOptionPriceStatus>? = null,
        productTokens: Collection<Token<PRODUCT>>? = null,
        egregiousQueryMode: MispricingEgregiousQueryMode = MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        currency: CurrencyUnit? = null,
    ): EntityYawnQueryBuilder<
        DbCatalogProductUniverseProductOptionPrice,
        DbCatalogProductUniverseProductOptionPriceTableDefType,
        > = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
        addEq(prices.brandToken, brandToken)
        addIssueTypeRestriction(prices, issueType)
        addEgregiousQueryModeRestriction(prices, capturedAtCutoff, egregiousQueryMode)
        if (statuses != null && statuses.isNotEmpty()) {
            addIn(prices.status, statuses.toList())
        }
        if (productTokens != null && productTokens.isNotEmpty()) {
            addIn(prices.productToken, productTokens.toList())
        }
        addCurrencyRestriction(prices, currency)
    }

    private val DEFAULT_BRAND_FACING_MISPRICING_ISSUE_STATUSES = listOf(
        ProductUniverseProductOptionPriceStatus.PENDING,
        ProductUniverseProductOptionPriceStatus.RESOLVED,
    )

    enum class MispricingEgregiousQueryMode {
        ALL_WITHIN_WINDOW,
        NON_EGREGIOUS_WITHIN_WINDOW,
        EGREGIOUS_WITHOUT_WINDOW,
        BOTH_WITH_EGREGIOUS_WITHOUT_WINDOW,
    }

    private data class EgregiousSqlFilter(
        val whereClause: String,
        val usesCapturedAtCutoff: Boolean,
    )

    private fun MispricingEgregiousQueryMode.toSqlFilter(): EgregiousSqlFilter = when (this) {
        MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW -> EgregiousSqlFilter(
            whereClause = "captured_at >= :capturedAtCutoff",
            usesCapturedAtCutoff = true,
        )
        MispricingEgregiousQueryMode.NON_EGREGIOUS_WITHIN_WINDOW -> EgregiousSqlFilter(
            whereClause = "captured_at >= :capturedAtCutoff AND is_egregious IS NOT TRUE",
            usesCapturedAtCutoff = true,
        )
        MispricingEgregiousQueryMode.EGREGIOUS_WITHOUT_WINDOW -> EgregiousSqlFilter(
            whereClause = "is_egregious = true",
            usesCapturedAtCutoff = false,
        )
        MispricingEgregiousQueryMode.BOTH_WITH_EGREGIOUS_WITHOUT_WINDOW -> EgregiousSqlFilter(
            whereClause = "(is_egregious = true OR " +
                "(is_egregious IS NOT TRUE AND captured_at >= :capturedAtCutoff))",
            usesCapturedAtCutoff = true,
        )
    }

    private fun YawnQueryScopeWithWhere<
        DbCatalogProductUniverseProductOptionPrice,
        DbCatalogProductUniverseProductOptionPrice,
        >.addEgregiousPending(
        prices: DbCatalogProductUniverseProductOptionPriceTableDefType,
        brandToken: Token<BRAND>,
        capturedAtCutoff: DateTime?,
    ) {
        addEq(prices.brandToken, brandToken)
        if (capturedAtCutoff != null) {
            addGe(prices.capturedAt, capturedAtCutoff)
        }
        addEq(prices.status, ProductUniverseProductOptionPriceStatus.PENDING)
        addEq(prices.isEgregious, true)
    }

    private fun <
        T : YawnQueryScopeWithWhere<
            DbCatalogProductUniverseProductOptionPrice,
            DbCatalogProductUniverseProductOptionPrice,
            >,
        > T.addEgregiousQueryModeRestriction(
        prices: DbCatalogProductUniverseProductOptionPriceTableDefType,
        capturedAtCutoff: DateTime,
        egregiousQueryMode: MispricingEgregiousQueryMode,
    ) {
        when (egregiousQueryMode) {
            MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW -> addGe(prices.capturedAt, capturedAtCutoff)
            MispricingEgregiousQueryMode.NON_EGREGIOUS_WITHIN_WINDOW -> {
                addGe(prices.capturedAt, capturedAtCutoff)
                addOr(
                    YawnRestrictions.isNull(prices.isEgregious),
                    YawnRestrictions.eq(prices.isEgregious, false),
                )
            }
            MispricingEgregiousQueryMode.EGREGIOUS_WITHOUT_WINDOW -> addEq(prices.isEgregious, true)
            MispricingEgregiousQueryMode.BOTH_WITH_EGREGIOUS_WITHOUT_WINDOW -> {
                addOr(
                    YawnRestrictions.eq(prices.isEgregious, true),
                    YawnRestrictions.and(
                        YawnRestrictions.or(
                            YawnRestrictions.isNull(prices.isEgregious),
                            YawnRestrictions.eq(prices.isEgregious, false),
                        ),
                        YawnRestrictions.ge(prices.capturedAt, capturedAtCutoff),
                    ),
                )
            }
        }
    }
}

private fun <
    T : YawnQueryScopeWithWhere<
        DbCatalogProductUniverseProductOptionPrice,
        DbCatalogProductUniverseProductOptionPrice,
        >,
    > T.addIssueScopeRestriction(
    prices: DbCatalogProductUniverseProductOptionPriceTableDefType,
    issueScope: MsrpEnforcementIssueScope?,
) {
    if (issueScope == null) return

    val openCycleWindowStart = issueScope.openCycleWindowStart
    if (openCycleWindowStart == null) {
        addGe(prices.capturedAt, issueScope.capturedAtCutoff)
        return
    }
    addOr(
        YawnRestrictions.ge(prices.capturedAt, issueScope.capturedAtCutoff),
        YawnRestrictions.ge(prices.readyForActionsAt, openCycleWindowStart),
    )
}

private fun <
    T : YawnQueryScopeWithWhere<
        DbCatalogProductUniverseProductOptionPrice,
        DbCatalogProductUniverseProductOptionPrice,
        >,
    > T.addIssueTypeRestriction(
    prices: DbCatalogProductUniverseProductOptionPriceTableDefType,
    issueType: ProductUniverseProductOptionPriceIssueType?,
) {
    if (issueType != null) {
        addEq(prices.issueType, issueType)
    }
}

private fun <
    T : YawnQueryScopeWithWhere<
        DbCatalogProductUniverseProductOptionPrice,
        DbCatalogProductUniverseProductOptionPrice,
        >,
    > T.addCurrencyRestriction(
    prices: DbCatalogProductUniverseProductOptionPriceTableDefType,
    currency: CurrencyUnit?,
) {
    if (currency != null) {
        addEq(prices.currency, currency)
    }
}
