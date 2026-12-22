package com.faire.catalogs.products.validation.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.product.exceptions.ProductValidationException.Type
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

internal object CustomizationProductWriteValidationMetric :
    LongCounterMetric<CustomizationProductWriteValidationMetric>(
        MetricDefinition(
            name = "faire.customization.product_write.validation",
            description = "Counts active product customizations validated on brand product writes, by outcome and " +
                "the customization rule that rejected them.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
            labels = listOf(
                Labels.OUTCOME,
                Labels.FAILURE_REASON,
                Labels.CUSTOMIZATION_TYPE,
            ),
        ),
    ) {
    enum class Outcome {
        ACCEPTED,
        REJECTED,
    }

    enum class FailureReason {
        NONE,
        INVALID_CUSTOMIZATION_MAX_CHARS,
        MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION,
        CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
        CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS,
        CUSTOMIZATION_FIELD_NAME_MISSING,
        CUSTOMIZATION_ALLOWED_VALUES_REQUIRED,
        CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES,
        CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES,
        CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED,
        CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES,
        CUSTOMIZATION_INSTRUCTIONS_TOO_LONG,
        OTHER,
    }

    enum class CustomizationTypeLabel {
        TEXT,
        LIST,
        IMAGE,
        UNKNOWN,
    }

    object Labels : MetricLabels<CustomizationProductWriteValidationMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val FAILURE_REASON = enumLabel<FailureReason>("failure_reason")
        val CUSTOMIZATION_TYPE = enumLabel<CustomizationTypeLabel>("customization_type")
    }

    fun recordAccepted(customizationType: CustomizationType?) {
        record(Outcome.ACCEPTED, FailureReason.NONE, customizationType)
    }

    fun recordRejected(failureType: Type, customizationType: CustomizationType?) {
        record(Outcome.REJECTED, failureType.toFailureReason(), customizationType)
    }

    private fun record(outcome: Outcome, failureReason: FailureReason, customizationType: CustomizationType?) {
        increment(
            Labels.OUTCOME withValue outcome,
            Labels.FAILURE_REASON withValue failureReason,
            Labels.CUSTOMIZATION_TYPE withValue customizationType.toLabel(),
        )
    }

    private fun Type.toFailureReason(): FailureReason = when (this) {
        Type.INVALID_CUSTOMIZATION_MAX_CHARS -> FailureReason.INVALID_CUSTOMIZATION_MAX_CHARS
        Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION -> FailureReason.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
        Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION ->
            FailureReason.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
        Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS -> FailureReason.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
        Type.CUSTOMIZATION_FIELD_NAME_MISSING -> FailureReason.CUSTOMIZATION_FIELD_NAME_MISSING
        Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED -> FailureReason.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED
        Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES -> FailureReason.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES
        Type.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES -> FailureReason.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES
        Type.CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED -> FailureReason.CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED
        Type.CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES -> FailureReason.CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES
        Type.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG -> FailureReason.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG
        else -> FailureReason.OTHER
    }

    private fun CustomizationType?.toLabel(): CustomizationTypeLabel = when (this) {
        CustomizationType.TEXT -> CustomizationTypeLabel.TEXT
        CustomizationType.LIST -> CustomizationTypeLabel.LIST
        CustomizationType.IMAGE -> CustomizationTypeLabel.IMAGE
        null -> CustomizationTypeLabel.UNKNOWN
    }
}
