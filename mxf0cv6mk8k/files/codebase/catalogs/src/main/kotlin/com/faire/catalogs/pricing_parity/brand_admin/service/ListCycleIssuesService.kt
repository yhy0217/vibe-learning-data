package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PaginationData
import com.faire.proto.pricing_parity.admin.CycleIssue
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum.CycleIssueStatus
import com.faire.proto.pricing_parity.admin.ListCycleIssuesResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val PRODUCT_NAME_CHUNK_SIZE = 500

/**
 * Lists the issues of one brand pricing issue cycle for the admin tab. [CycleIssueLoader] loads the issues that
 * belong to the cycle. The counts cover all of them; the status filter, the order (open first, then product name)
 * and the page apply to the listed rows.
 *
 * An MSRP row's appeal is the newest appeal on any feedback linked to its price issue. With
 * MSRP_BRAND_LEVEL_APPEALS_260921 on, a brand-level appeal decision also covers issues flagged after the appeal was
 * submitted; those issues have no feedback link, so they show no appeal. Every row of a WSP cycle shows the newest
 * appeal on the cycle's source audit.
 *
 * Reads only, from the primary, with no RPC.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListCycleIssuesService @Inject constructor(
    private val transactor: Transactor,
) {
    fun list(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        statuses: Set<CycleIssueStatus>,
        pageNumber: Int,
        pageSize: Int,
    ): ListCycleIssuesResponse = transactor.callPrimaryReadOnly { session ->
        val dbCycle = BrandPricingIssueCycleQueries.findByTokenOrNull(session, cycleToken)
            ?.takeIf { it.brandToken == brandToken }
            ?: throw notFound("Pricing issue cycle $cycleToken not found for brand $brandToken")
        val (wspAuditToken, issues) = CycleIssueLoader.load(session, dbCycle)

        val listed = if (statuses.isEmpty()) issues else issues.filter { it.resolved.status in statuses }
        val productNames = findProductNames(session, listed.mapToSet { it.productToken })
        val page = listed
            .asSequence()
            .sortedWith(
                compareByDescending<ListedCycleIssue> { it.resolved.isOpen }
                    .thenBy(nullsLast()) { productNames[it.productToken]?.lowercase() }
                    .thenBy { it.productOptionToken.id }
                    .thenBy { it.issueTokenId },
            )
            .drop(((pageNumber - 1L) * pageSize).coerceAtMost(listed.size.toLong()).toInt())
            .take(pageSize)
            .toList()

        ListCycleIssuesResponse(
            paginationData = PaginationData(
                pageSize = pageSize.toLong(),
                pageNumber = pageNumber.toLong(),
                totalResults = listed.size.toLong(),
                pageCount = (listed.size + pageSize - 1L) / pageSize,
            ),
            issues = if (wspAuditToken != null) {
                buildWspRows(session, dbCycle, wspAuditToken, page.filterIsInstance<ListedCycleIssue.Wsp>(), productNames)
            } else {
                buildMsrpRows(session, dbCycle, page.filterIsInstance<ListedCycleIssue.Msrp>(), productNames)
            },
            counts = CycleIssueLoader.counts(issues),
        )
    }

    private fun buildMsrpRows(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
        page: List<ListedCycleIssue.Msrp>,
        productNames: Map<Token<PRODUCT>, String>,
    ): List<CycleIssue> {
        if (page.isEmpty()) return listOf()
        val rows = page.map { it.row }
        val priceTokens = rows.map { it.token }
        val optionTokens = rows.mapToSet { it.productOptionToken }
        val pricesByToken = ProductUniverseProductOptionPriceQueries
            .findByBrandAndTokens(session, dbCycle.brandToken, priceTokens)
            .associateBy { it.token }
        val optionNames = ProductOptionQueries.findUntranslatedNamesByTokens(session, optionTokens)
        val faireRetailPrices = ProductOptionPriceQueries
            .findRetailPricesByOptionTokensAndCurrencies(
                session,
                optionTokens,
                pricesByToken.values.mapNotNullToSet { it.referenceMsrp.currency?.toCurrencyUnit() },
            )
            .mapNotNull { price -> price.toFaireMoney()?.let { (price.productOptionToken to it.currency) to it } }
            .toMap()
        val feedbackTokensByPrice = MispricingResolutionFeedbackIssueQueries
            .findFeedbackTokensByPriceTokens(session, priceTokens)
        val appeals = MsrpViolationAppealQueries.findRefsByBrandTokenAndFeedbackTokens(
            session,
            dbCycle.brandToken,
            feedbackTokensByPrice.values.flatten().toSet(),
        )

        return page.map { issue ->
            val row = issue.row
            val price = pricesByToken[row.token]
            val feedbackTokens = feedbackTokensByPrice[row.token].orEmpty()
            CycleIssue(
                optionPriceToken = row.token.id,
                productToken = row.productToken.id,
                productName = productNames[row.productToken],
                productOptionToken = row.productOptionToken.id,
                productOptionName = optionNames[row.productOptionToken],
                status = issue.resolved.status,
                isOpen = issue.resolved.isOpen,
                fairePrice = price?.referenceMsrp?.let { faireRetailPrices[row.productOptionToken to it.currency] },
                referencePrice = price?.referenceMsrp,
                referenceSource = row.source.name,
                referenceUrl = price?.sourceUrl,
                referenceCapturedAt = row.capturedAt.millis,
                msrpAppealToken = appeals.firstOrNull { it.feedbackToken in feedbackTokens }?.appealToken?.id,
                createdAt = price?.createdAt?.millis,
                resolvedAt = row.statusChangedAt
                    ?.takeIf { row.status == ProductUniverseProductOptionPriceStatus.RESOLVED }
                    ?.millis,
                rawStatus = row.status.name,
                isEgregious = row.isEgregious,
                deadlineAt = dbCycle.actionDeadlineAt?.takeIf { issue.resolved.isOpen }?.millis,
                issueType = row.issueType.name,
            )
        }
    }

    private fun buildWspRows(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        page: List<ListedCycleIssue.Wsp>,
        productNames: Map<Token<PRODUCT>, String>,
    ): List<CycleIssue> {
        if (page.isEmpty()) return listOf()
        val violations = page.map { it.violation }
        val audit = CatalogPricingViolationAuditQueries.findByTokenOrNull(session, auditToken)
        val appealToken = CatalogPricingViolationAuditAppealQueries
            .findByPricingViolationAuditToken(session, auditToken, maxResults = 1)
            .firstOrNull()
            ?.token
        val optionNames = ProductOptionQueries.findUntranslatedNamesByTokens(
            session,
            violations.mapToSet { it.productOptionToken },
        )
        val faireWholesalePrices = violations.groupBy { it.priceRegion }.flatMap { (priceRegion, regionViolations) ->
            ProductOptionPriceQueries
                .findActivePricesByProductOptionTokensAndPriceRegion(
                    session,
                    regionViolations.mapToSet { it.productOptionToken },
                    priceRegion,
                )
                .mapNotNull { price ->
                    val currency = price.currency ?: return@mapNotNull null
                    val cents = price.wholesalePriceCents ?: return@mapNotNull null
                    (priceRegion to price.productOptionToken) to FaireMoney(amountCents = cents, currency = currency.code)
                }
        }.toMap()
        val deadlineAt: DateTime? = dbCycle.actionDeadlineAt ?: audit?.deadlineAt

        return page.map { issue ->
            val violation = issue.violation
            CycleIssue(
                wspViolationToken = violation.token.id,
                productToken = violation.productToken.id,
                productName = productNames[violation.productToken],
                productOptionToken = violation.productOptionToken.id,
                productOptionName = optionNames[violation.productOptionToken],
                status = issue.resolved.status,
                isOpen = issue.resolved.isOpen,
                fairePrice = faireWholesalePrices[violation.priceRegion to violation.productOptionToken],
                referencePrice = violation.targetPrice,
                referenceSource = audit?.verificationType?.name,
                referenceUrl = violation.sourceProductLink?.toString(),
                wspAppealToken = appealToken?.id,
                createdAt = violation.createdAt.millis,
                resolvedAt = violation.resolvedAt?.millis,
                rawStatus = violation.violationState.name,
                deadlineAt = deadlineAt?.takeIf { issue.resolved.isOpen }?.millis,
            )
        }
    }

    private fun findProductNames(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, String> = productTokens.chunked(PRODUCT_NAME_CHUNK_SIZE).fold(mapOf()) { names, chunk ->
        names + ProductQueries.findNamesByTokens(session, chunk)
    }
}
