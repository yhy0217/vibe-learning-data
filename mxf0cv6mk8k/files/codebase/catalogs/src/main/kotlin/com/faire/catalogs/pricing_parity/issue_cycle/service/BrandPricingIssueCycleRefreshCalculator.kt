package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.NoWrite
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.OpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/** Determines how a brand's pricing issue cycle should change from the latest pricing data. */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object BrandPricingIssueCycleRefreshCalculator {
    /**
     * Possible decisions:
     * - NoWrite — Nothing to open/update/close.
     * - OpenCycle — No open row; start a program window.
     * - UpdateOpenCycle — Keep the open row; refresh timestamps / countAsViolation.
     * - CloseOpenCycle — Set windowEnd + close reason; do not open a replacement in the same refresh.
     */
    fun decide(
        input: BrandPricingIssueCycleRefreshInput,
        now: DateTime,
    ): BrandPricingIssueCycleRefreshDecision {
        val openCycle = input.history.openCycle
        if (openCycle != null) {
            return decideForOpenCycle(openCycle, input, now)
        }

        val newPasses = ProgramPassFactory.candidates(input).filter { it.isNewPass(input.history) }
        if (newPasses.size > 1) {
            logger.error(
                "Multiple pricing issue cycle programs are eligible",
                CustomLogDetails.metadata("programs" to newPasses.map { it.program }),
            )
        }
        val pass = newPasses.firstOrNull() ?: return NoWrite
        val timestamps = pass.timestamps
        val windowStart = timestamps.windowStart ?: return NoWrite
        return OpenCycle(
            program = pass.program,
            windowStart = windowStart,
            countAsViolation = pass.countsAsViolation(),
            sourceAuditToken = timestamps.sourceAuditToken,
            firstIngestion = timestamps.firstIngestion,
            lastIngestion = timestamps.lastIngestion,
            firstCaptureAt = timestamps.firstCaptureAt,
            lastCaptureAt = timestamps.lastCaptureAt,
        )
    }

    private fun decideForOpenCycle(
        openCycle: OpenCycleSnapshot,
        input: BrandPricingIssueCycleRefreshInput,
        now: DateTime,
    ): BrandPricingIssueCycleRefreshDecision {
        val pass = ProgramPassFactory.forOpenCycle(openCycle, input) ?: return NoWrite
        val countAsViolation = openCycle.countAsViolation || pass.countsAsViolation()
        val close: CloseOpenCycle? = if (pass.hasAppealHold(openCycle.windowStart)) {
            null
        } else {
            pass.buildCloseDecision(openCycle.windowStart, now, countAsViolation)
        }
        if (close != null) {
            return close
        }

        val timestamps = pass.timestamps
        return UpdateOpenCycle(
            countAsViolation = countAsViolation,
            firstIngestion = timestamps.firstIngestion,
            lastIngestion = timestamps.lastIngestion ?: now,
            firstCaptureAt = timestamps.firstCaptureAt,
            lastCaptureAt = timestamps.lastCaptureAt,
        )
    }
}
