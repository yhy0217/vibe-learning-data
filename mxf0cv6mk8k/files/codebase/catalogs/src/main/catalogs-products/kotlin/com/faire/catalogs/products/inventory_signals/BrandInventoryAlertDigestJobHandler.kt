package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERTS_ENABLED_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_BRAND_PUSH_CAP_MINUTES
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.DELIVERY_DISABLED
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.SENT
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.UNPUBLISHED
import com.faire.catalogs.persistence.queries.ProductInventoryStatusTransitionQueries
import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.DeliveryAction
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.ExperimentArm
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric.Outcome
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestRowMetric
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.MAX_PENDING_AGE_HOURS
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.MAX_PENDING_ROWS
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.NOTIFIED_REASONS
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestSuppressor
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertEventBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.StaleObjectStateException
import org.joda.time.DateTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventoryAlertDigestJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val eventPublisher: EventPublisher,
) : JobHandler<BrandInventoryAlertDigestJob> {

    override fun handle(job: BrandInventoryAlertDigestJob): JobRun {
        if (!settings.get(job.brandToken, INVENTORY_ALERTS_ENABLED_261006)) {
            BrandInventoryAlertDigestMetric.record(Outcome.DISABLED)
            return JobRun.done()
        }
        val result = try {
            transactor.callPrimary { session -> digest(session, job.brandToken) }
        } catch (e: Exception) {
            if (e.isOptimisticLockFailure()) {
                return JobRun.retry(cause = e)
            }
            throw e
        }
        recordTelemetry(result)
        return JobRun.done()
    }

    private fun digest(session: WriteSession, brandToken: Token<BRAND>): DigestResult {
        val pending = ProductInventoryStatusTransitionQueries.findPendingByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = MAX_PENDING_ROWS,
        )
        if (pending.isEmpty()) {
            return DigestResult(outcome = Outcome.EMPTY)
        }
        val now = clock.currentDateTime()
        val capMillis = TimeUnit.MINUTES.toMillis(settings.get(INVENTORY_ALERT_BRAND_PUSH_CAP_MINUTES))
        val capEndsAt = ProductInventoryStatusTransitionQueries
            .singleOrNullLatestNotifiedAtByBrandToken(session, brandToken, NOTIFIED_REASONS)
            ?.plus(capMillis)
        if (capEndsAt != null && capEndsAt.isAfter(now)) {
            jobPublisher.delayedPublish(BrandInventoryAlertDigestJob(brandToken = brandToken), capEndsAt)
            return DigestResult(outcome = Outcome.DEFERRED)
        }

        val cutoverEpochMillis = settings.get(INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS)
        val reasons = BrandInventoryAlertDigestSuppressor.suppressionReasons(
            session = session,
            brandToken = brandToken,
            oldestFirstPending = pending,
            now = now,
            capEndsAt = capEndsAt,
            maxPendingAgeHours = if (cutoverEpochMillis > 0L) MAX_PENDING_AGE_HOURS else null,
        )
        val alertable = pending.filter { reasons[it] == null }
        val digestToken = UUID.randomUUID().toString()
        val outcome: Outcome
        val resolved: Map<DbProductInventoryStatusTransition, ProductInventoryStatusTransitionReason>
        var eligibility: DigestEligibility? = null
        if (alertable.isEmpty()) {
            outcome = Outcome.ALL_SUPPRESSED
            resolved = pending.associateWith { reasons.getValue(it) }
        } else {
            val event = BrandInventoryAlertEventBuilder.buildEvent(session, brandToken, digestToken, alertable)
            if (event == null) {
                outcome = Outcome.NO_EVENT
                resolved = pending.associateWith { transition -> reasons[transition] ?: UNPUBLISHED }
            } else {
                val priorExposed = hasPriorExposure(session, brandToken, cutoverEpochMillis)
                val inTreatment = settings.getAndRecordAssignment(brandToken, INVENTORY_ALERT_PUSH_XP_261006)
                val arm = if (inTreatment) ExperimentArm.TREATMENT else ExperimentArm.CONTROL
                val deliveryAction: DeliveryAction
                when {
                    !inTreatment -> {
                        outcome = Outcome.CONTROL
                        deliveryAction = DeliveryAction.CONTROL_SUPPRESSED
                        resolved = pending.associateWith { transition -> reasons[transition] ?: EXPERIMENT_CONTROL }
                    }
                    !settings.get(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204) -> {
                        outcome = Outcome.DELIVERY_DISABLED
                        deliveryAction = DeliveryAction.KILL_SWITCH_SUPPRESSED
                        resolved = pending.associateWith { transition -> reasons[transition] ?: DELIVERY_DISABLED }
                    }
                    else -> {
                        outcome = Outcome.SENT
                        deliveryAction = DeliveryAction.SENT
                        resolved = pending.associateWith { transition -> reasons[transition] ?: SENT }
                        eventPublisher.publish(event)
                    }
                }
                eligibility = DigestEligibility(
                    brandToken = brandToken,
                    digestToken = digestToken,
                    arm = arm,
                    priorExposed = priorExposed,
                    deliveryAction = deliveryAction,
                    alertableProductCount = event.products.size,
                    oldestStatusChangedAt = event.oldestStatusChangedAt,
                )
            }
        }
        for ((transition, reason) in resolved) {
            transition.markNotified(
                notifiedAt = now,
                digestToken = digestToken,
                reason = reason,
            )
            session.update(transition)
        }

        if (pending.size >= MAX_PENDING_ROWS) {
            if (outcome == Outcome.SENT || outcome == Outcome.CONTROL) {
                jobPublisher.delayedPublish(BrandInventoryAlertDigestJob(brandToken = brandToken), now.plus(capMillis))
            } else {
                jobPublisher.publish(BrandInventoryAlertDigestJob(brandToken = brandToken))
            }
        }
        return DigestResult(
            outcome = outcome,
            reasonCounts = resolved.values.groupingBy { it }.eachCount(),
            eligibility = eligibility,
        )
    }

    private fun hasPriorExposure(
        session: WriteSession,
        brandToken: Token<BRAND>,
        cutoverEpochMillis: Long,
    ): Boolean {
        if (cutoverEpochMillis <= 0L) {
            return false
        }
        return ProductInventoryStatusTransitionQueries.existsNotifiedByBrandTokenBefore(
            session = session,
            brandToken = brandToken,
            reasons = listOf(SENT),
            notifiedBefore = cutoverEpochMillis.toDateTime(),
        )
    }

    private fun recordTelemetry(result: DigestResult) {
        BrandInventoryAlertDigestMetric.record(result.outcome)
        for ((reason, count) in result.reasonCounts) {
            BrandInventoryAlertDigestRowMetric.recordRows(reason, count)
        }
        val eligibility = result.eligibility ?: return
        BrandInventoryAlertDigestEligibilityMetric.record(
            arm = eligibility.arm,
            priorExposed = eligibility.priorExposed,
            deliveryAction = eligibility.deliveryAction,
        )
        logger.info(
            message = "brand_inventory_alert_digest_eligibility",
            metadata = mapOf(LogMetadataKeys.BRAND_TOKEN to eligibility.brandToken.id) + CustomLogDetails.metadata(
                "digest_token" to eligibility.digestToken,
                "experiment_arm" to eligibility.arm.name.lowercase(),
                "prior_exposed" to eligibility.priorExposed.toString(),
                "delivery_action" to eligibility.deliveryAction.name.lowercase(),
                "alertable_product_count" to eligibility.alertableProductCount.toString(),
                "oldest_status_changed_at" to eligibility.oldestStatusChangedAt.millis.toString(),
            ),
        )
    }

    private fun Throwable.isOptimisticLockFailure(): Boolean =
        generateSequence(this) { it.cause }.any { it is StaleObjectStateException || it is OptimisticLockException }

    private data class DigestResult(
        val outcome: Outcome,
        val reasonCounts: Map<ProductInventoryStatusTransitionReason, Int> = mapOf(),
        val eligibility: DigestEligibility? = null,
    )

    private data class DigestEligibility(
        val brandToken: Token<BRAND>,
        val digestToken: String,
        val arm: ExperimentArm,
        val priorExposed: Boolean,
        val deliveryAction: DeliveryAction,
        val alertableProductCount: Int,
        val oldestStatusChangedAt: DateTime,
    )
}
