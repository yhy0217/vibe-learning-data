package com.faire.misk.validation

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object InputValidationRolloutSettings : ObjectSettingsCollectionDefinition(ProductArea.VALIDATION) {
    val INPUT_VALIDATION_MONITOR_ONLY: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
        When true, this service still runs input validation on endpoints annotated @EnableInputValidation
        and still logs every failure from ValidationResultHandler, but invalid requests are NOT rejected
        with a 400.

        Set this to true for a service that is about to annotate its first endpoints, then watch that service's
        logs for @custom_log_details.validationOutcome:MONITOR_ONLY, grouping by
        @custom_log_details.validationMessageName to see which requests would be rejected. Once it is quiet
        across a full traffic cycle, set this back to false to begin rejecting. Use
        INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES to hold back individual request messages that are
        still failing rather than keeping the whole service in monitor mode.

        Monitor mode does not reject, so it has no back-pressure: a high-QPS endpoint with failing input
        logs on every request for as long as this is on.

        For a service that is already enforcing, setting this to true is an immediate off-switch that does
        not need a deploy.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = false,
    )

    val INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES: ServiceSetting<Set<String>> by serviceConfiguration(
        docs = """
        Simple class names of request messages that run input validation in monitor mode in this service,
        even when the service is otherwise enforcing, e.g. "UpdateProductOptionMeasurementsRequest".
        Failures are logged but the request is not rejected.

        This is the per-message escape hatch for the long tail of a rollout, once a service is enforcing
        everything else. The values are the same names ValidationResultHandler logs, so an entry can be
        copied straight out of the log line. Note that these are simple names rather than fully qualified
        ones, so within one service two request messages sharing a name share one entry.
        """.trimIndent(),
        defaultValue = setOf(),
        defaultTestValue = setOf(),
    )
}
