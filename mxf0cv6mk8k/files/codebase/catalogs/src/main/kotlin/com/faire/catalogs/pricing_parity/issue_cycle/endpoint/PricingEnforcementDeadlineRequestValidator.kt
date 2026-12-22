package com.faire.catalogs.pricing_parity.issue_cycle.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest

internal object PricingEnforcementDeadlineRequestValidator {
    fun validateExtendRequest(request: ExtendPricingEnforcementDeadlineRequest) {
        requireRequestNotNull(request.newDeadlineAt) { "newDeadlineAt is required" }
        requireRequestNotNullOrBlank(request.reason) { "reason must not be blank" }
    }
}
