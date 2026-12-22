package com.faire.shipments.shipping_labels

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.shipments.metrics.ShippingLabelPdfConversionDurationMetric
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Outcome
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Reason
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Source
import com.faire.shipments.metrics.ShippingLabelPdfDownloadSizeMetric
import kotlin.time.TimeSource

/**
 * Tracks how one label conversion attempt ends so [record] emits exactly one
 * [ShippingLabelPdfConversionMetric] increment, plus the duration and download size distributions. An attempt
 * that is never classified is an unexpected failure.
 */
internal class ShippingLabelPdfConversionAttempt(private val layout: Layout) {
    var source: Source = Source.UNKNOWN

    private val startedAt = TimeSource.Monotonic.markNow()
    private var outcome: Outcome? = null
    private var reason: Reason = Reason.UNEXPECTED_ERROR
    private var downloadedBytes: Int? = null

    fun downloaded(sizeBytes: Int) {
        downloadedBytes = sizeBytes
    }

    fun reject(reason: Reason, message: String): ApiException = classify(Outcome.REJECTED, reason, message)

    fun fail(reason: Reason, message: String): ApiException = classify(Outcome.FAILED, reason, message)

    fun markFailedWithoutError() {
        outcome = Outcome.FAILED
    }

    fun markSucceededUnlessClassified() {
        if (outcome == null) {
            outcome = Outcome.SUCCESS
            reason = Reason.NONE
        }
    }

    fun record() {
        val finalOutcome = outcome ?: Outcome.FAILED
        ShippingLabelPdfConversionMetric.record(
            source = source,
            outcome = finalOutcome,
            layout = layout,
            reason = reason,
        )
        ShippingLabelPdfConversionDurationMetric.record(
            startedAt.elapsedNow().inWholeMilliseconds,
            ShippingLabelPdfConversionDurationMetric.Labels.SOURCE withValue source,
            ShippingLabelPdfConversionDurationMetric.Labels.OUTCOME withValue finalOutcome,
            ShippingLabelPdfConversionDurationMetric.Labels.LAYOUT withValue layout,
        )
        val sizeBytes = downloadedBytes
        if (sizeBytes != null) {
            ShippingLabelPdfDownloadSizeMetric.record(
                sizeBytes,
                ShippingLabelPdfDownloadSizeMetric.Labels.SOURCE withValue source,
                ShippingLabelPdfDownloadSizeMetric.Labels.LAYOUT withValue layout,
            )
        }
    }

    private fun classify(outcome: Outcome, reason: Reason, message: String): ApiException {
        this.outcome = outcome
        this.reason = reason
        return badRequest(message)
    }
}
