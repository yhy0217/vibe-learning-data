package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.session.RequestInformation
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

internal object CustomizationCartWriteValidationMetric : LongCounterMetric<CustomizationCartWriteValidationMetric>(
    MetricDefinition(
        name = "faire.customization.cart_write.validation",
        description = "Counts each retailer customization answer checked on a cart write, by outcome and the " +
            "customization rule that rejected it. An answer counts as accepted even if a later check rejects " +
            "the request, so this is a per-answer pass rate, not a rate of successful cart writes.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
        labels = listOf(
            Labels.OUTCOME,
            Labels.FAILURE_REASON,
            Labels.CUSTOMIZATION_TYPE,
            Labels.CLIENT,
        ),
    ),
) {
    enum class Outcome {
        ACCEPTED,
        REJECTED,
    }

    enum class FailureReason {
        NONE,
        TYPE_MISMATCH,
        TEXT_REQUIRED,
        TEXT_TOO_LONG,
        INVALID_ALLOWED_VALUE,
        MISSING_FILE,
        FILE_NOT_OWNED,
        UNSUPPORTED_BY_CLIENT,
        INCOMPLETE_CUSTOMIZATION,
    }

    enum class CustomizationTypeLabel {
        TEXT,
        LIST,
        IMAGE,
        UNKNOWN,
    }

    enum class Client {
        WEB,
        IOS,
        ANDROID,
        UNKNOWN,
    }

    object Labels : MetricLabels<CustomizationCartWriteValidationMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val FAILURE_REASON = enumLabel<FailureReason>("failure_reason")
        val CUSTOMIZATION_TYPE = enumLabel<CustomizationTypeLabel>("customization_type")
        val CLIENT = enumLabel<Client>("client")
    }

    fun record(
        failureReason: FailureReason,
        customizationType: CustomizationType?,
        requestInformation: RequestInformation?,
    ) {
        increment(
            Labels.OUTCOME withValue if (failureReason == FailureReason.NONE) Outcome.ACCEPTED else Outcome.REJECTED,
            Labels.FAILURE_REASON withValue failureReason,
            Labels.CUSTOMIZATION_TYPE withValue customizationType.toLabel(),
            Labels.CLIENT withValue requestInformation.toClient(),
        )
    }

    private fun CustomizationType?.toLabel(): CustomizationTypeLabel = when (this) {
        CustomizationType.TEXT -> CustomizationTypeLabel.TEXT
        CustomizationType.LIST -> CustomizationTypeLabel.LIST
        CustomizationType.IMAGE -> CustomizationTypeLabel.IMAGE
        null -> CustomizationTypeLabel.UNKNOWN
    }

    private fun RequestInformation?.toClient(): Client = when {
        this == null -> Client.UNKNOWN
        isIosApp -> Client.IOS
        isAndroidApp -> Client.ANDROID
        isWeb -> Client.WEB
        else -> Client.UNKNOWN
    }
}
