package com.faire.catalogs.pricing_parity.issue_cycle.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.PricingEnforcementDeadlineRequestValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val REASON = "Brand is waiting on a supplier price list"
private const val NEW_DEADLINE_AT_MILLIS = 1_789_000_000_000L
private const val BLANK_REASON_MESSAGE = "reason must not be blank"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlineRequestValidatorTest {
    @Test
    fun `rejects a missing new deadline`() {
        assertThatThrownBy {
            PricingEnforcementDeadlineRequestValidator.validateExtendRequest(
                ExtendPricingEnforcementDeadlineRequest(reason = REASON),
            )
        }.isBadRequest("newDeadlineAt is required")
    }

    @Test
    fun `rejects an empty reason`() {
        assertThatThrownBy {
            PricingEnforcementDeadlineRequestValidator.validateExtendRequest(extendRequest(reason = ""))
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    @Test
    fun `rejects a whitespace-only reason`() {
        assertThatThrownBy {
            PricingEnforcementDeadlineRequestValidator.validateExtendRequest(extendRequest(reason = "   "))
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    private fun extendRequest(reason: String): ExtendPricingEnforcementDeadlineRequest =
        ExtendPricingEnforcementDeadlineRequest(newDeadlineAt = NEW_DEADLINE_AT_MILLIS, reason = reason)
}
