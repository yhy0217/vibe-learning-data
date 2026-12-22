package com.faire.catalogs.pricing_parity.issue_cycle.service

import org.joda.time.DateTime

internal sealed interface PricingEnforcementDeadlineChangeDecision {
    data object Unchanged : PricingEnforcementDeadlineChangeDecision

    data class Change(
        val previousDeadlineAt: DateTime,
        val newDeadlineAt: DateTime,
    ) : PricingEnforcementDeadlineChangeDecision

    data class Rejected(val message: String) : PricingEnforcementDeadlineChangeDecision
}
