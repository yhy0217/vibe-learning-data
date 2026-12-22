package com.faire.catalogs.pricing_parity.mispricing.outreach.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.email.service.findBrandTokensSentSince
import com.faire.catalogs.settings.PricingResolutionSettings.OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_CAP_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Loads brands eligible for the underpriced mispricing-resolution outreach, a motion kept separate from overpriced
 * outreach (see [MispricingOutreachEligibilityQuery]). A brand is eligible when it has PENDING underpriced rows in
 * the lookback window, has **no unresolved overpriced issues** (any overpriced row in a status outside
 * `TERMINAL_STATUS` — so we never run both motions at once, which also subsumes precedence without cross-query
 * coordination), is outside its own underpriced-outreach cap ([UNDERPRICED_OUTREACH_CAP_DAYS]), and outside the
 * cross-motion cooldown ([OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS] after an overpriced-outreach send).
 *
 * Unlike overpriced outreach this is intentionally **not** gated on the egregious-enforcement toggle
 * (`BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525`); enforcement is an overpricing concern captured here by the
 * "no active overpricing" check.
 */
internal interface UnderpricedMispricingOutreachEligibilityQuery {
    fun loadRows(): List<UnderpricedMispricingOutreachBrandRow>

    /**
     * Loads brands due for the underpriced outreach **reminder**: brands that still satisfy every eligibility
     * condition above except its own repeat-outreach cap — the cross-motion cooldown applies here too, so a reminder
     * never lands right after an overpriced send — whose underpriced-outreach send is at least
     * [UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS] calendar days old but no older than
     * [UNDERPRICED_OUTREACH_CAP_DAYS], and whose underpriced-outreach-reminder send (if any) predates that outreach.
     * `pendingIssueCount` is recounted now, so it reflects what the brand still has left to resolve.
     *
     * Comparing the two sends against each other rather than against a fixed reminder day means a brand missed on
     * its due day — a skipped run, a deploy window — is still picked up the next time the task runs, and is still
     * reminded exactly once per outreach.
     */
    fun loadReminderRows(): List<UnderpricedMispricingOutreachBrandRow>
}

internal data class UnderpricedMispricingOutreachBrandRow(
    val brandToken: Token<BRAND>,
    val pendingIssueCount: Long,
)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RealUnderpricedMispricingOutreachEligibilityQuery @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
) : UnderpricedMispricingOutreachEligibilityQuery {

    override fun loadRows(): List<UnderpricedMispricingOutreachBrandRow> {
        val now = clock.currentDateTime()
        val cappedSinceExclusive = now.minusDays(settings.get(UNDERPRICED_OUTREACH_CAP_DAYS).toInt())

        val rows = loadBaseRows(now)
        val brandTokens = rows.mapToSet { it.brandToken }

        val capped = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = brandTokens,
            emailType = MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED,
            sinceExclusive = cappedSinceExclusive,
            endExclusive = now.plusSeconds(1),
        )

        return rows.filterNot { it.brandToken in capped }
    }

    override fun loadReminderRows(): List<UnderpricedMispricingOutreachBrandRow> {
        val now = clock.currentDateTime()
        // Day granularity, so the offset counts calendar days rather than hinging on the hour the task happens to run.
        val outreachSentBefore = now.withTimeAtStartOfDay()
            .minusDays(settings.get(UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS).toInt())
            .plusDays(1)
        // Sends older than the repeat-outreach cap are not reminded: those brands are due a fresh outreach instead.
        val cycleStart = now.minusDays(settings.get(UNDERPRICED_OUTREACH_CAP_DAYS).toInt())
        val isEligible = { sentAt: DateTime, reminderSentAt: DateTime? ->
            sentAt.isBefore(outreachSentBefore) &&
                sentAt.isAfter(cycleStart) &&
                // A reminder predating this send belongs to an earlier outreach, so it does not count.
                reminderSentAt?.isAfter(sentAt) != true
        }

        val rows = loadBaseRows(now)
        val brandTokens = rows.mapToSet { it.brandToken }

        val outreachSentAt = msrpEmailSendTrackingService.getLastSentAtByBrand(
            brandTokens,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED,
        )
        val reminderSentAt = msrpEmailSendTrackingService.getLastSentAtByBrand(
            brandTokens,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER,
        )

        return rows.filter { row ->
            val sentAt = outreachSentAt[row.brandToken] ?: return@filter false
            isEligible(sentAt, reminderSentAt[row.brandToken])
        }
    }

    /**
     * Brands with PENDING underpriced rows in the lookback window, no unresolved overpriced issues, and
     * no recent overpriced send: the cohort shared by [loadRows] and [loadReminderRows] before each applies its own
     * underpriced-outreach-send window.
     *
     * Takes [now] and reads [transactor] rather than an already-open read session: the cross-motion cooldown's
     * Dynamo read must not run inside a SQL transaction, so the SQL-only steps run in their own transaction and the
     * cooldown check runs separately.
     */
    private fun loadBaseRows(now: DateTime): List<UnderpricedMispricingOutreachBrandRow> {
        val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        val cooldownSinceExclusive = now.minusDays(settings.get(OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS).toInt())

        val sqlResult = transactor.callReplicaReadOnly { session ->
            val candidateBrandTokens = ProductUniverseProductOptionPriceQueries.findBrandTokensWithPendingPricesSince(
                session = session,
                capturedAtCutoff = capturedAtCutoff,
                issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
            )
            if (candidateBrandTokens.isEmpty()) {
                return@callReplicaReadOnly BaseRowsSqlResult(setOf(), mapOf(), mapOf())
            }

            // Underpriced eligibility only counts PENDING underpriced rows.
            val underpricedCounts = ProductUniverseProductOptionPriceQueries.countByBrandTokensAndStatusesGrouped(
                session = session,
                brandTokens = candidateBrandTokens,
                capturedAtCutoff = capturedAtCutoff,
                statuses = listOf(ProductUniverseProductOptionPriceStatus.PENDING),
                issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
            )
            // Overpricing gate: skip a brand that still has any non-terminal overpriced issue.
            val unresolvedStatuses = ProductUniverseProductOptionPriceStatus.entries.filterNot {
                it in ProductUniverseProductOptionPriceStatus.TERMINAL_STATUS
            }
            val overpricedCounts = ProductUniverseProductOptionPriceQueries.countByBrandTokensAndStatusesGrouped(
                session = session,
                brandTokens = candidateBrandTokens,
                capturedAtCutoff = capturedAtCutoff,
                statuses = unresolvedStatuses,
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            )
            BaseRowsSqlResult(candidateBrandTokens, underpricedCounts, overpricedCounts)
        }
        val candidateBrandTokens = sqlResult.candidateBrandTokens
        if (candidateBrandTokens.isEmpty()) {
            return listOf()
        }

        // Not nested in the transaction above: this Dynamo read must not run inside a SQL transaction.
        // Cross-motion cooldown, applied to reminders as well as first sends: a brand that heard from the
        // overpriced motion recently is not put into back-to-back pricing emails, even once those overpriced rows
        // are resolved.
        val cooldownBlocked = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = candidateBrandTokens,
            emailType = MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED,
            sinceExclusive = cooldownSinceExclusive,
            endExclusive = now.plusSeconds(1),
        )

        return candidateBrandTokens.mapNotNull { brandToken ->
            val underpricedPending =
                sqlResult.underpricedCounts[brandToken]?.get(ProductUniverseProductOptionPriceStatus.PENDING) ?: 0L
            val unresolvedOverpriced = sqlResult.overpricedCounts[brandToken].orEmpty().values.sum()

            val eligible = underpricedPending > 0L &&
                unresolvedOverpriced == 0L &&
                brandToken !in cooldownBlocked
            if (eligible) {
                UnderpricedMispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = underpricedPending)
            } else {
                null
            }
        }
    }

    /** The purely-SQL half of [loadBaseRows], before the cross-motion cooldown check is applied. */
    private data class BaseRowsSqlResult(
        val candidateBrandTokens: Set<Token<BRAND>>,
        val underpricedCounts: Map<Token<BRAND>, Map<ProductUniverseProductOptionPriceStatus, Long>>,
        val overpricedCounts: Map<Token<BRAND>, Map<ProductUniverseProductOptionPriceStatus, Long>>,
    )
}
