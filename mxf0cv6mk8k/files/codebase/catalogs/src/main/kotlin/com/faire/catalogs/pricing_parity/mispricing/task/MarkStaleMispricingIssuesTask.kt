package com.faire.catalogs.pricing_parity.mispricing.task
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALENESS_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALE_MAX_PER_RUN
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Marks aged-out non-egregious PENDING mispricing issues STALE in capped batches, so frequent runs
 * drain the backlog. Does no work while [MISPRICING_ISSUE_STALENESS_ENABLED] is off.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MarkStaleMispricingIssuesTask @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val mispricingIssueService: MsrpMispricingIssueService,
) : Task {
    override fun doWork() {
        if (!settings.get(MISPRICING_ISSUE_STALENESS_ENABLED)) return

        val capturedAtCutoff = clock.currentDateTime().minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        val maxRecords = settings.get(MISPRICING_ISSUE_STALE_MAX_PER_RUN).toInt()

        val markedCount = mispricingIssueService.markStaleIssues(
            capturedAtCutoff = capturedAtCutoff,
            maxRecords = maxRecords,
        )

        logger.info(
            "mark_stale_mispricing_issues_task_completed",
            mapOf(
                "markedCount" to markedCount,
                "maxRecords" to maxRecords,
            ),
        )
    }
}
