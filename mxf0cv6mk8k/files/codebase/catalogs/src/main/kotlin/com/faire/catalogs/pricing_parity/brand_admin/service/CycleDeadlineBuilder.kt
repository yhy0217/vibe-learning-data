package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeCalculator
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.CycleDeadline
import com.faire.proto.pricing_parity.admin.CycleDeadline.ChangeNotAllowedReason
import com.faire.proto.pricing_parity.admin.DeadlineChange
import org.joda.time.DateTime

/**
 * Builds an MSRP or Amazon cycle's [CycleDeadline], with the same checks and bounds as
 * [PricingEnforcementDeadlineService] applies to a change. With no current deadline, the deadline can't change and no
 * reason is set.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object CycleDeadlineBuilder {
    fun build(
        now: DateTime,
        isOpen: Boolean,
        currentDeadlineAt: DateTime?,
        originalDeadlineAt: DateTime?,
        changesOldestFirst: List<DeadlineChange>,
        deadlineChangesEnabled: Boolean,
    ): CycleDeadline {
        val allowedRange = if (currentDeadlineAt != null && originalDeadlineAt != null) {
            PricingEnforcementDeadlineChangeCalculator.allowedRange(
                now = now,
                currentDeadlineAt = currentDeadlineAt,
                originalDeadlineAt = originalDeadlineAt,
            )
        } else {
            null
        }
        val notAllowedReason = when {
            !isOpen -> ChangeNotAllowedReason.CYCLE_CLOSED
            !deadlineChangesEnabled -> ChangeNotAllowedReason.FEATURE_DISABLED
            currentDeadlineAt == null -> null
            allowedRange == null -> ChangeNotAllowedReason.DEADLINE_PASSED
            else -> null
        }
        val canChange = isOpen && deadlineChangesEnabled && allowedRange != null
        return CycleDeadline(
            actionDeadlineAt = currentDeadlineAt?.millis,
            originalDeadlineAt = originalDeadlineAt?.millis,
            canChange = canChange,
            changeNotAllowedReason = notAllowedReason,
            earliestAllowedDeadlineAt = allowedRange?.start?.millis?.takeIf { canChange },
            latestAllowedDeadlineAt = allowedRange?.endInclusive?.millis?.takeIf { canChange },
            changes = changesOldestFirst,
        )
    }
}
