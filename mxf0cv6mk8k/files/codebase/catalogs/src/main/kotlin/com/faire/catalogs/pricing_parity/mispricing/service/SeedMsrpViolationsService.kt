package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.product.pricing.SeedMsrpViolationsResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import kotlin.random.Random

private const val SEED_CANONICAL_CRAWL_TOKEN_PREFIX = "seed_"
private const val SEED_RUN_ID_PREFIX = "seed/"
private const val SEED_DAG_ID = "seed-msrp-violations"

internal enum class MsrpViolationSeedPath {
    STREAM,
    BRAND_BATCH,
}

internal data class MsrpViolationSeedRequest(
    val brandToken: Token<BRAND>,
    val path: MsrpViolationSeedPath,
    val count: Int,
    val egregiousCount: Int,
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val source: ProductUniverseProductOptionPriceSource,
    val status: ProductUniverseProductOptionPriceStatus,
    val canonicalCrawlToken: String?,
    val openCycle: Boolean,
    val actionDeadlineOffsetMinutes: Long? = null,
    val capturedDaysAgo: Int = 0,
)

/**
 * Staging seeding of MSRP issues through [MsrpMispricingIssueService], so the creation gates (cooldowns,
 * exemptions, duplicates) apply exactly as for real ingestion and every skip is reported by reason.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMsrpViolationsService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val cycleService: BrandPricingIssuesCycleService,
    private val settings: Settings,
) {
    /**
     * Builds one issue for each of the first [MsrpViolationSeedRequest.count] seedable options of the brand,
     * with a reference MSRP from [MispricingSeedDistribution.referenceMsrpFromRetail], and creates them along
     * [MsrpViolationSeedRequest.path]. Without a canonical crawl token, `seed_<epochMillis>` is used, so only a
     * rerun with an explicit token is skipped as a duplicate.
     */
    fun seed(request: MsrpViolationSeedRequest): SeedMsrpViolationsResponse {
        val now = clock.currentDateTime()
        val issues = buildIssues(
            request = request,
            canonicalCrawlToken = request.canonicalCrawlToken ?: "$SEED_CANONICAL_CRAWL_TOKEN_PREFIX${now.millis}",
            now = now,
        )
        return when (request.path) {
            MsrpViolationSeedPath.STREAM -> toResponse(
                plannedIssues = issues.map { issue ->
                    PlannedMsrpMispricingIssue(issue, msrpMispricingIssueService.createOrSkip(issue).skipReason())
                },
                cycleToken = null,
            )
            MsrpViolationSeedPath.BRAND_BATCH -> seedBrandBatch(request, issues, now)
        }
    }

    private fun seedBrandBatch(
        request: MsrpViolationSeedRequest,
        issues: List<MsrpMispricingIssue>,
        now: DateTime,
    ): SeedMsrpViolationsResponse {
        val runId = "$SEED_RUN_ID_PREFIX${now.millis}"
        val ingestion = msrpMispricingIssueService.ingestBrandBatch(request.brandToken, runId, issues)
        val deadlineAt = request.actionDeadlineOffsetMinutes?.let { now.plusMinutes(it.toInt()) }
        val outreachAt = deadlineAt?.minusDays(settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS).toInt())
        val cycleToken = if (request.openCycle) {
            cycleService.openCycleForBatch(
                brandToken = request.brandToken,
                createdIssues = ingestion.openIssues,
                dagId = SEED_DAG_ID,
                run = MsrpViolationBatchRun(
                    runId = runId,
                    runAt = now,
                    ingestedAt = clock.currentDateTime(),
                    issueCount = issues.size,
                    createdCount = ingestion.summary.createdCount,
                ),
                windowStart = outreachAt?.let { minOf(it, now) },
            )
        } else {
            null
        }
        if (cycleToken != null && deadlineAt != null && outreachAt != null) {
            stampDeadline(request.brandToken, ingestion.openIssues, outreachAt, deadlineAt)
        }
        return toResponse(ingestion.plannedIssues, cycleToken)
    }

    private fun stampDeadline(
        brandToken: Token<BRAND>,
        openIssues: List<MsrpMispricingIssue>,
        outreachAt: DateTime,
        deadlineAt: DateTime,
    ) {
        transactor.callPrimary { session ->
            openIssues.mapNotNull { it.issueKey }.forEach { (optionToken, crawlToken) ->
                ProductUniverseProductOptionPriceQueries.findByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = optionToken,
                    canonicalCrawlToken = crawlToken,
                )?.stampReadyForActionsAt(session, outreachAt)
            }
            val dbCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!
            cycleService.overrideActionDeadline(session, dbCycle, deadlineAt)
        }
    }

    private fun buildIssues(
        request: MsrpViolationSeedRequest,
        canonicalCrawlToken: String,
        now: DateTime,
    ): List<MsrpMispricingIssue> = transactor.callPrimaryReadOnly { session ->
        val shopCurrency = BrandQueries.findByToken(session, request.brandToken).shopCurrency
        val random = Random.Default
        MispricingSeedOptionQueries.findSeedableOptionTokens(
            session = session,
            brandToken = request.brandToken,
            shopCurrency = shopCurrency,
            maxResults = request.count,
        )
            .asSequence()
            .mapNotNull { optionToken ->
                val dbOption = ProductOptionQueries.findByToken(session, optionToken)
                val retailMinor = dbOption.prices
                    .firstOrNull { it.retailPriceCents != null && it.currency == shopCurrency }
                    ?.retailPriceCents
                    ?: return@mapNotNull null
                val referenceMsrpCents = MispricingSeedDistribution.referenceMsrpFromRetail(
                    retailMinor = retailMinor,
                    currencyCode = shopCurrency.code,
                    issueType = request.issueType,
                ).amountCents ?: return@mapNotNull null
                MsrpMispricingIssue(
                    brandToken = request.brandToken,
                    productOptionToken = optionToken,
                    productToken = dbOption.productToken,
                    referenceMsrpCents = referenceMsrpCents,
                    currency = shopCurrency.code,
                    pageOptionToken = null,
                    canonicalCrawlToken = canonicalCrawlToken,
                    capturedAt = now.minusDays(request.capturedDaysAgo).withZone(DateTimeZone.UTC),
                    status = request.status,
                    rankingScore = random.nextDouble(),
                    isEgregious = false,
                    sourceUrl = MispricingSeedDistribution.sourceUrlForSeed(request.source, random),
                    sellerRelationship = null,
                    source = request.source,
                    issueType = request.issueType,
                    sourceProductOptionName = null,
                )
            }
            .mapIndexed { index, issue -> issue.copy(isEgregious = index < request.egregiousCount) }
            .toList()
    }

    private fun toResponse(
        plannedIssues: List<PlannedMsrpMispricingIssue>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
    ): SeedMsrpViolationsResponse {
        val summary = MsrpMispricingIssueBatchSummary.from(plannedIssues)
        return SeedMsrpViolationsResponse(
            createdCount = summary.createdCount,
            skippedCountByReason = summary.skippedCountByReason,
            blockedPrograms = plannedIssues
                .asSequence()
                .mapNotNull { it.skipReason as? MispricingIssueCreateSkipReason.BrandProgramBlocked }
                .flatMap { it.programs }
                .map { it.name }
                .distinct()
                .sorted()
                .toList(),
            createdProductOptionTokens = plannedIssues
                .filter { it.skipReason == null }
                .map { it.issue.productOptionToken.id },
            cycleToken = cycleToken?.id,
        )
    }

    private fun MsrpMispricingIssueCreateOutcome.skipReason(): MispricingIssueCreateSkipReason? = when (this) {
        is MsrpMispricingIssueCreateOutcome.Created -> null
        is MsrpMispricingIssueCreateOutcome.Skipped -> reason
    }
}
