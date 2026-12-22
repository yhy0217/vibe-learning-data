package com.faire.catalogs.pricing_parity.issue_cycle.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.WspCycleWriteOutcome
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.pricing_parity.issue_cycle.BrandPricingIssueCycleRPCServiceCloseWspCycleBlockingServer
import com.faire.proto.pricing_parity.issue_cycle.BrandPricingIssueCycleRPCServiceOpenWspCycleBlockingServer
import com.faire.proto.pricing_parity.issue_cycle.BrandPricingIssueCycleRPCServiceStampWspCycleDeadlineBlockingServer
import com.faire.proto.pricing_parity.issue_cycle.CloseWspCycleRequest
import com.faire.proto.pricing_parity.issue_cycle.CloseWspCycleResponse
import com.faire.proto.pricing_parity.issue_cycle.OpenWspCycleRequest
import com.faire.proto.pricing_parity.issue_cycle.OpenWspCycleResponse
import com.faire.proto.pricing_parity.issue_cycle.StampWspCycleDeadlineRequest
import com.faire.proto.pricing_parity.issue_cycle.StampWspCycleDeadlineResponse
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class WspCycleRPCAction @Inject constructor(
    private val cycleService: BrandPricingIssuesCycleService,
) :
    WebAction,
    BrandPricingIssueCycleRPCServiceOpenWspCycleBlockingServer,
    BrandPricingIssueCycleRPCServiceStampWspCycleDeadlineBlockingServer,
    BrandPricingIssueCycleRPCServiceCloseWspCycleBlockingServer {

    @BackendAccess
    @LogRequest
    @EnableInputValidation
    override fun OpenWspCycle(request: OpenWspCycleRequest): OpenWspCycleResponse {
        val cycleToken = cycleService.openCycleForWspAudit(
            brandToken = request.brandToken!!.toToken(),
            auditToken = request.auditToken!!.toToken(),
            windowStart = request.windowStart!!.toDateTime(),
        ) ?: return OpenWspCycleResponse(notOpenedReason = OpenWspCycleResponse.NotOpenedReason.OPEN_CYCLE_EXISTS)
        return OpenWspCycleResponse(cycleToken = cycleToken.id)
    }

    @BackendAccess
    @LogRequest
    @LogResponse
    @EnableInputValidation
    override fun StampWspCycleDeadline(request: StampWspCycleDeadlineRequest): StampWspCycleDeadlineResponse {
        val outcome = cycleService.stampWspCycleDeadline(
            brandToken = request.brandToken!!.toToken(),
            auditToken = request.auditToken!!.toToken(),
            deadlineAt = request.deadlineAt!!.toDateTime(),
        )
        return StampWspCycleDeadlineResponse(outcome = outcome.toStampOutcome())
    }

    @BackendAccess
    @LogRequest
    @LogResponse
    @EnableInputValidation
    override fun CloseWspCycle(request: CloseWspCycleRequest): CloseWspCycleResponse {
        val outcome = when (request.closeReason!!) {
            CloseWspCycleRequest.CloseReason.NO_VIOLATIONS -> cycleService.closeWspCycleWithNoViolations(
                brandToken = request.brandToken!!.toToken(),
                auditToken = request.auditToken!!.toToken(),
                windowEnd = request.windowEnd!!.toDateTime(),
            )
            CloseWspCycleRequest.CloseReason.CLOSE_REASON_UNKNOWN -> throw badRequest("closeReason must be set")
        }
        return CloseWspCycleResponse(outcome = outcome.toCloseOutcome())
    }

    private fun WspCycleWriteOutcome.toStampOutcome(): StampWspCycleDeadlineResponse.Outcome = when (this) {
        WspCycleWriteOutcome.APPLIED -> StampWspCycleDeadlineResponse.Outcome.APPLIED
        WspCycleWriteOutcome.ALREADY_APPLIED -> StampWspCycleDeadlineResponse.Outcome.ALREADY_APPLIED
        WspCycleWriteOutcome.NO_OPEN_CYCLE -> StampWspCycleDeadlineResponse.Outcome.NO_OPEN_CYCLE
        WspCycleWriteOutcome.AUDIT_MISMATCH -> StampWspCycleDeadlineResponse.Outcome.AUDIT_MISMATCH
    }

    private fun WspCycleWriteOutcome.toCloseOutcome(): CloseWspCycleResponse.Outcome = when (this) {
        WspCycleWriteOutcome.APPLIED -> CloseWspCycleResponse.Outcome.APPLIED
        WspCycleWriteOutcome.ALREADY_APPLIED -> CloseWspCycleResponse.Outcome.ALREADY_APPLIED
        WspCycleWriteOutcome.NO_OPEN_CYCLE -> CloseWspCycleResponse.Outcome.NO_OPEN_CYCLE
        WspCycleWriteOutcome.AUDIT_MISMATCH -> CloseWspCycleResponse.Outcome.AUDIT_MISMATCH
    }
}
