package com.faire.misk.web

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object MiskWebExceptionSettings : ObjectSettingsCollectionDefinition(ProductArea.WEBSERVER) {
    val ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            When enabled, Misk HTTP timeout exception mappers return a JSON ApiError body (Content-Type
            application/json) matching Jersey backend-web. When disabled, they return the plaintext body
            Timeout. Status codes are unchanged: 529 for RuntimeTimeoutException and 503 for
            java.util.concurrent.TimeoutException.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-03",
    )
}
