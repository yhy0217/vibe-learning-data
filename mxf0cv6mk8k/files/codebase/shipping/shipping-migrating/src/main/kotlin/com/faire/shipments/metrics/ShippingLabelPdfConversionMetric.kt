package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * One increment per shipping label PDF conversion attempt. [Outcome.REJECTED] covers input validation and cap
 * violations, [Outcome.FAILED] covers unexpected errors. [Reason.NONE] is used exactly when the outcome is
 * [Outcome.SUCCESS].
 */
internal object ShippingLabelPdfConversionMetric : LongCounterMetric<ShippingLabelPdfConversionMetric>(
    MetricDefinition(
        name = "faire.shipments.shipping_label_pdf.conversion",
        description = "Counts shipping label PDF conversion attempts by label source, outcome, request layout and " +
            "rejection or failure reason.",
        unit = MetricUnit.ATTEMPT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.SOURCE,
            Labels.OUTCOME,
            Labels.LAYOUT,
            Labels.REASON,
        ),
    ),
) {
    enum class Source {
        PNG_ASSEMBLY,
        PDF_PASSTHROUGH,
        FEDEX_LETTER_CROP,

        /** The attempt ended before the label format was known (invalid URL, host check, download errors). */
        UNKNOWN,
    }

    enum class Outcome {
        SUCCESS,
        REJECTED,
        FAILED,
    }

    enum class Layout {
        STANDARD,
        LETTER_ONE_UP,
        LETTER_TWO_PER_PAGE,
        ;

        companion object {
            fun of(letter: Boolean, twoPerPage: Boolean): Layout = when {
                !letter -> STANDARD
                twoPerPage -> LETTER_TWO_PER_PAGE
                else -> LETTER_ONE_UP
            }
        }
    }

    enum class Reason {
        NONE,
        DOWNLOAD_TOO_LARGE,
        PNG_DIMENSIONS,
        PNG_PIXELS,
        HOST_NOT_PERMITTED,
        INVALID_URL,
        UNSUPPORTED_FORMAT,
        DOWNLOAD_HTTP_ERROR,
        UNEXPECTED_ERROR,
    }

    object Labels : MetricLabels<ShippingLabelPdfConversionMetric>() {
        val SOURCE = enumLabel<Source>(
            name = "source",
            description = "How the label was produced, or unknown when the attempt ended before the format was known",
        )

        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the conversion succeeded, was rejected by a cap or validation, or failed",
        )

        val LAYOUT = enumLabel<Layout>(
            name = "layout",
            description = "Page layout requested for the PDF this label is converted for",
        )

        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Why the attempt was rejected or failed; none for successful attempts",
        )
    }

    fun record(source: Source, outcome: Outcome, layout: Layout, reason: Reason) {
        increment(
            Labels.SOURCE withValue source,
            Labels.OUTCOME withValue outcome,
            Labels.LAYOUT withValue layout,
            Labels.REASON withValue reason,
        )
    }
}
