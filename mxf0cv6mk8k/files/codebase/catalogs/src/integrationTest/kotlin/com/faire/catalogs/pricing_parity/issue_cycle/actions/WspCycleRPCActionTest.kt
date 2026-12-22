package com.faire.catalogs.pricing_parity.issue_cycle.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.PricingParityRPCServiceClientsTestModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.issue_cycle.BrandPricingIssueCycleRPCServiceClient
import com.faire.proto.pricing_parity.issue_cycle.CloseWspCycleRequest
import com.faire.proto.pricing_parity.issue_cycle.CloseWspCycleRequest.CloseReason
import com.faire.proto.pricing_parity.issue_cycle.CloseWspCycleResponse
import com.faire.proto.pricing_parity.issue_cycle.OpenWspCycleRequest
import com.faire.proto.pricing_parity.issue_cycle.OpenWspCycleResponse
import com.faire.proto.pricing_parity.issue_cycle.StampWspCycleDeadlineRequest
import com.faire.proto.pricing_parity.issue_cycle.StampWspCycleDeadlineResponse
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val TIMESTAMP_MILLIS = 1_793_000_000_000L
private const val DEADLINE_MILLIS = 1_793_691_200_000L

private val BRAND_TOKEN: Token<BRAND> = Token.generate<BRAND>()
private val AUDIT_TOKEN: Token<PRICING_VIOLATION_AUDIT> = Token.generate<PRICING_VIOLATION_AUDIT>()

private val VALID_OPEN_REQUEST = OpenWspCycleRequest(
    brandToken = BRAND_TOKEN.id,
    auditToken = AUDIT_TOKEN.id,
    windowStart = TIMESTAMP_MILLIS,
)

private val VALID_STAMP_REQUEST = StampWspCycleDeadlineRequest(
    brandToken = BRAND_TOKEN.id,
    auditToken = AUDIT_TOKEN.id,
    deadlineAt = DEADLINE_MILLIS,
)

private val VALID_CLOSE_REQUEST = CloseWspCycleRequest(
    brandToken = BRAND_TOKEN.id,
    auditToken = AUDIT_TOKEN.id,
    closeReason = CloseReason.NO_VIOLATIONS,
    windowEnd = TIMESTAMP_MILLIS,
)

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class WspCycleRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        PricingParityRPCServiceClientsTestModule,
    )

    @Inject
    private lateinit var brandPricingIssueCycleRPCServiceClient: BrandPricingIssueCycleRPCServiceClient

    @Test
    fun `OpenWspCycle returns the token of the cycle it opens`() {
        val request = VALID_OPEN_REQUEST.copy(brandToken = Token.generate<BRAND>().id)

        val response = brandPricingIssueCycleRPCServiceClient.OpenWspCycle().executeBlocking(request)

        with(response) {
            assertThat(cycleToken).startsWith(BRAND_PRICING_ISSUE_CYCLE.prefix)
            assertThat(notOpenedReason).isNull()
        }
    }

    @Test
    fun `OpenWspCycle returns OPEN_CYCLE_EXISTS when the brand has a cycle open for another audit`() {
        val request = VALID_OPEN_REQUEST.copy(brandToken = Token.generate<BRAND>().id)
        brandPricingIssueCycleRPCServiceClient.OpenWspCycle().executeBlocking(request)

        val response = brandPricingIssueCycleRPCServiceClient.OpenWspCycle()
            .executeBlocking(request.copy(auditToken = Token.generate<PRICING_VIOLATION_AUDIT>().id))

        assertThat(response).isEqualTo(
            OpenWspCycleResponse(notOpenedReason = OpenWspCycleResponse.NotOpenedReason.OPEN_CYCLE_EXISTS),
        )
    }

    @Test
    fun `StampWspCycleDeadline returns the outcome of each stamp`() {
        val brandToken = Token.generate<BRAND>().id
        val request = VALID_STAMP_REQUEST.copy(brandToken = brandToken)

        val noOpenCycle = stamp(request)
        brandPricingIssueCycleRPCServiceClient.OpenWspCycle().executeBlocking(
            VALID_OPEN_REQUEST.copy(brandToken = brandToken),
        )
        val auditMismatch = stamp(request.copy(auditToken = Token.generate<PRICING_VIOLATION_AUDIT>().id))
        val applied = stamp(request)
        val alreadyApplied = stamp(request)

        assertThat(listOf(noOpenCycle, auditMismatch, applied, alreadyApplied)).containsExactly(
            StampWspCycleDeadlineResponse.Outcome.NO_OPEN_CYCLE,
            StampWspCycleDeadlineResponse.Outcome.AUDIT_MISMATCH,
            StampWspCycleDeadlineResponse.Outcome.APPLIED,
            StampWspCycleDeadlineResponse.Outcome.ALREADY_APPLIED,
        )
    }

    @Test
    fun `CloseWspCycle returns the outcome of each close`() {
        val brandToken = Token.generate<BRAND>().id
        val request = VALID_CLOSE_REQUEST.copy(brandToken = brandToken)

        val noOpenCycle = close(request)
        brandPricingIssueCycleRPCServiceClient.OpenWspCycle().executeBlocking(
            VALID_OPEN_REQUEST.copy(brandToken = brandToken),
        )
        val auditMismatch = close(request.copy(auditToken = Token.generate<PRICING_VIOLATION_AUDIT>().id))
        val applied = close(request)
        val alreadyApplied = close(request)

        assertThat(listOf(noOpenCycle, auditMismatch, applied, alreadyApplied)).containsExactly(
            CloseWspCycleResponse.Outcome.NO_OPEN_CYCLE,
            CloseWspCycleResponse.Outcome.AUDIT_MISMATCH,
            CloseWspCycleResponse.Outcome.APPLIED,
            CloseWspCycleResponse.Outcome.ALREADY_APPLIED,
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidOpenRequests")
    fun `OpenWspCycle rejects an invalid request`(expectedMessage: String, request: OpenWspCycleRequest) {
        assertThatThrownBy {
            brandPricingIssueCycleRPCServiceClient.OpenWspCycle().executeBlocking(request)
        }.isGrpcInvalidArgument(expectedMessage)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidStampRequests")
    fun `StampWspCycleDeadline rejects an invalid request`(
        expectedMessage: String,
        request: StampWspCycleDeadlineRequest,
    ) {
        assertThatThrownBy {
            brandPricingIssueCycleRPCServiceClient.StampWspCycleDeadline().executeBlocking(request)
        }.isGrpcInvalidArgument(expectedMessage)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCloseRequests")
    fun `CloseWspCycle rejects an invalid request`(expectedMessage: String, request: CloseWspCycleRequest) {
        assertThatThrownBy {
            brandPricingIssueCycleRPCServiceClient.CloseWspCycle().executeBlocking(request)
        }.isGrpcInvalidArgument(expectedMessage)
    }

    private fun stamp(request: StampWspCycleDeadlineRequest): StampWspCycleDeadlineResponse.Outcome? =
        brandPricingIssueCycleRPCServiceClient.StampWspCycleDeadline().executeBlocking(request).outcome

    private fun close(request: CloseWspCycleRequest): CloseWspCycleResponse.Outcome? =
        brandPricingIssueCycleRPCServiceClient.CloseWspCycle().executeBlocking(request).outcome

    companion object {
        @JvmStatic
        fun invalidOpenRequests(): List<Arguments> = listOf(
            Arguments.of(
                "Validation failed: OpenWspCycleRequest - brandToken: Field is required",
                VALID_OPEN_REQUEST.copy(brandToken = null),
            ),
            Arguments.of(
                "Validation failed: OpenWspCycleRequest - brandToken: Invalid BRAND token format",
                VALID_OPEN_REQUEST.copy(brandToken = AUDIT_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: OpenWspCycleRequest - auditToken: Field is required",
                VALID_OPEN_REQUEST.copy(auditToken = null),
            ),
            Arguments.of(
                "Validation failed: OpenWspCycleRequest - auditToken: Invalid PRICING_VIOLATION_AUDIT token format",
                VALID_OPEN_REQUEST.copy(auditToken = BRAND_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: OpenWspCycleRequest - windowStart: Field is required",
                VALID_OPEN_REQUEST.copy(windowStart = null),
            ),
        )

        @JvmStatic
        fun invalidStampRequests(): List<Arguments> = listOf(
            Arguments.of(
                "Validation failed: StampWspCycleDeadlineRequest - brandToken: Field is required",
                VALID_STAMP_REQUEST.copy(brandToken = null),
            ),
            Arguments.of(
                "Validation failed: StampWspCycleDeadlineRequest - brandToken: Invalid BRAND token format",
                VALID_STAMP_REQUEST.copy(brandToken = AUDIT_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: StampWspCycleDeadlineRequest - auditToken: Field is required",
                VALID_STAMP_REQUEST.copy(auditToken = null),
            ),
            Arguments.of(
                "Validation failed: StampWspCycleDeadlineRequest - auditToken: " +
                    "Invalid PRICING_VIOLATION_AUDIT token format",
                VALID_STAMP_REQUEST.copy(auditToken = BRAND_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: StampWspCycleDeadlineRequest - deadlineAt: Field is required",
                VALID_STAMP_REQUEST.copy(deadlineAt = null),
            ),
        )

        @JvmStatic
        fun invalidCloseRequests(): List<Arguments> = listOf(
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - brandToken: Field is required",
                VALID_CLOSE_REQUEST.copy(brandToken = null),
            ),
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - brandToken: Invalid BRAND token format",
                VALID_CLOSE_REQUEST.copy(brandToken = AUDIT_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - auditToken: Field is required",
                VALID_CLOSE_REQUEST.copy(auditToken = null),
            ),
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - auditToken: Invalid PRICING_VIOLATION_AUDIT token format",
                VALID_CLOSE_REQUEST.copy(auditToken = BRAND_TOKEN.id),
            ),
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - closeReason: Field is required",
                VALID_CLOSE_REQUEST.copy(closeReason = null),
            ),
            Arguments.of(
                "closeReason must be set",
                VALID_CLOSE_REQUEST.copy(closeReason = CloseReason.CLOSE_REASON_UNKNOWN),
            ),
            Arguments.of(
                "Validation failed: CloseWspCycleRequest - windowEnd: Field is required",
                VALID_CLOSE_REQUEST.copy(windowEnd = null),
            ),
        )
    }
}
