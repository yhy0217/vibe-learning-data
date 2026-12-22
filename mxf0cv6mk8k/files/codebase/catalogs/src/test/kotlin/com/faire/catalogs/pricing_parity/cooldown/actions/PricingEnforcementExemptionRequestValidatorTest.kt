package com.faire.catalogs.pricing_parity.cooldown.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionRequestValidator.validateGrantRequest
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionRequestValidator.validateRevokeRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionRequest
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val REASON = "Brand has an approved MAP policy exception"
private const val WHITESPACE_REASON = "   "
private const val MAX_REASON_LENGTH = 1000
private const val BLANK_REASON_MESSAGE = "reason must not be blank"
private const val REASON_TOO_LONG_MESSAGE = "reason must be at most 1000 characters"
private const val MISSING_EXPIRY_MESSAGE = "expiresAt is required"
private const val EXPIRY_NOT_IN_FUTURE_MESSAGE = "expiresAt must be in the future"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val PAST = DateTime.parse("2026-09-14T12:00:00.000Z")
private val EXPIRES_AT = DateTime.parse("2027-09-15T12:00:00.000Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementExemptionRequestValidatorTest {
    @Test
    fun `grant rejects an empty reason`() {
        assertThatThrownBy {
            validateGrantRequest(request = grantRequest(reason = ""), now = NOW)
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    @Test
    fun `grant rejects a whitespace-only reason`() {
        assertThatThrownBy {
            validateGrantRequest(request = grantRequest(reason = WHITESPACE_REASON), now = NOW)
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    @Test
    fun `grant rejects a reason longer than the maximum length`() {
        assertThatThrownBy {
            validateGrantRequest(request = grantRequest(reason = "a".repeat(MAX_REASON_LENGTH + 1)), now = NOW)
        }.isBadRequest(REASON_TOO_LONG_MESSAGE)
    }

    @Test
    fun `grant accepts a reason at the maximum length`() {
        assertThatCode {
            validateGrantRequest(request = grantRequest(reason = "a".repeat(MAX_REASON_LENGTH)), now = NOW)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `grant rejects a missing expiry`() {
        assertThatThrownBy {
            validateGrantRequest(request = GrantPricingEnforcementExemptionRequest(reason = REASON), now = NOW)
        }.isBadRequest(MISSING_EXPIRY_MESSAGE)
    }

    @Test
    fun `grant rejects an expiry equal to now`() {
        assertThatThrownBy {
            validateGrantRequest(request = grantRequest(expiresAt = NOW), now = NOW)
        }.isBadRequest(EXPIRY_NOT_IN_FUTURE_MESSAGE)
    }

    @Test
    fun `grant rejects an expiry in the past`() {
        assertThatThrownBy {
            validateGrantRequest(request = grantRequest(expiresAt = PAST), now = NOW)
        }.isBadRequest(EXPIRY_NOT_IN_FUTURE_MESSAGE)
    }

    @Test
    fun `grant accepts a reason with a future expiry`() {
        assertThatCode {
            validateGrantRequest(request = grantRequest(), now = NOW)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `revoke rejects an empty reason`() {
        assertThatThrownBy {
            validateRevokeRequest(RevokePricingEnforcementExemptionRequest(reason = ""))
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    @Test
    fun `revoke rejects a whitespace-only reason`() {
        assertThatThrownBy {
            validateRevokeRequest(RevokePricingEnforcementExemptionRequest(reason = WHITESPACE_REASON))
        }.isBadRequest(BLANK_REASON_MESSAGE)
    }

    @Test
    fun `revoke rejects a reason longer than the maximum length`() {
        assertThatThrownBy {
            validateRevokeRequest(RevokePricingEnforcementExemptionRequest(reason = "a".repeat(MAX_REASON_LENGTH + 1)))
        }.isBadRequest(REASON_TOO_LONG_MESSAGE)
    }

    @Test
    fun `revoke accepts a reason`() {
        assertThatCode {
            validateRevokeRequest(RevokePricingEnforcementExemptionRequest(reason = REASON))
        }.doesNotThrowAnyException()
    }

    private fun grantRequest(
        reason: String = REASON,
        expiresAt: DateTime = EXPIRES_AT,
    ): GrantPricingEnforcementExemptionRequest = GrantPricingEnforcementExemptionRequest(
        reason = reason,
        expiresAt = expiresAt.millis,
    )
}
