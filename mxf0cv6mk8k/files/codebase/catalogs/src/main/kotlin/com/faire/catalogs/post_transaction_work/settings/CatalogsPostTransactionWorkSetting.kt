package com.faire.catalogs.post_transaction_work.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object CatalogsPostTransactionWorkSetting : ObjectSettingsCollectionDefinition(ProductArea.COCKROACH_DB) {
    val CATALOGS_PTW_KAFKA_SHADOW_ENABLED: ServiceSetting<Boolean> by serviceConfiguration(
        docs = "Enable PTW Kafka shadow observer metrics/logs and scheduled synthetic canary publishes. Does not control Kafka offsets.",
        defaultValue = false,
        defaultTestValue = true,
    )

    val CATALOGS_PTW_KAFKA_CANARY_CADENCE: ServiceSetting<DurationValue> by serviceConfiguration(
        docs = "Interval between scheduled PTW Kafka canary publishes (1–5 seconds).",
        defaultValue = DurationValue.ofSeconds(5),
    )
}
