package com.faire.catalogs.pricing_parity.cooldown.task

import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_COOLDOWN_PRUNE_MAX_PER_RUN
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PruneExpiredBrandPricingIssueCooldownsTask @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val transactor: Transactor,
    private val cooldownService: BrandPricingIssueCooldownService,
) : Task {
    override fun doWork() {
        if (!settings.get(BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED)) return

        val maxResults = settings.get(BRAND_PRICING_ISSUE_COOLDOWN_PRUNE_MAX_PER_RUN).toInt()
        val brandTokens = transactor.callReplicaReadOnly { session ->
            BrandPricingIssueCooldownQueries.findBrandTokensWithNextExpirationAtOrBefore(
                session = session,
                now = clock.currentDateTime(),
                maxResults = maxResults,
            )
        }

        val failedCount = brandTokens.count { brandToken ->
            try {
                cooldownService.refresh(brandToken)
                false
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to prune expired brand pricing issue cooldowns",
                    CustomLogDetails.metadata("brandToken" to brandToken.id),
                )
                true
            }
        }

        logger.info(
            "prune_expired_brand_pricing_issue_cooldowns_task_completed",
            CustomLogDetails.metadata(
                "brandCount" to brandTokens.size,
                "failedCount" to failedCount,
                "maxResults" to maxResults,
            ),
        )
    }
}
