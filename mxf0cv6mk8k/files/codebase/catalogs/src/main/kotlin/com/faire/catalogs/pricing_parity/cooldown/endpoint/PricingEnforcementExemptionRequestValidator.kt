package com.faire.catalogs.pricing_parity.cooldown.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.common.toDateTime
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionRequest
import org.joda.time.DateTime

private const val MAX_REASON_LENGTH = 1000

internal object PricingEnforcementExemptionRequestValidator {
    fun validateGrantRequest(
        request: GrantPricingEnforcementExemptionRequest,
        now: DateTime,
    ) {
        validateReason(request.reason)
        val expiresAt = requireRequestNotNull(request.expiresAt) { "expiresAt is required" }
        requireRequest(expiresAt.toDateTime().isAfter(now)) { "expiresAt must be in the future" }
    }

    fun validateRevokeRequest(request: RevokePricingEnforcementExemptionRequest) {
        validateReason(request.reason)
    }

    private fun validateReason(reason: String?) {
        val nonBlankReason = requireRequestNotNullOrBlank(reason) { "reason must not be blank" }
        requireRequest(nonBlankReason.length <= MAX_REASON_LENGTH) {
            "reason must be at most $MAX_REASON_LENGTH characters"
        }
    }
}
