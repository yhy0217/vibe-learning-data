package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.catalogs.post_transaction_work.kafka_pilot.metrics.ShadowRecordsMetric
import com.faire.catalogs.post_transaction_work.kafka_pilot.metrics.ShadowSourceAgeMetric
import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val shadowLogger = SlowLogger(Logger.getLogger(ProductArea.COCKROACH_DB))
private val syntheticIdPattern = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

@Singleton
internal class PtwShadowObserver @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
) {
    fun record(route: Route, events: List<PtwShadowEvent>) {
        if (!settings.get(CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_SHADOW_ENABLED)) return

        val now = clock.currentInstant()
        for (event in events) {
            val sample = event.sample(now)
            ShadowRecordsMetric.increment(
                ShadowRecordsMetric.Labels.ROUTE withValue route,
                ShadowRecordsMetric.Labels.KIND withValue sample.kind,
            )
            val ageMillis = sample.ageMillis
            if (ageMillis != null) {
                ShadowSourceAgeMetric.record(
                    ageMillis,
                    ShadowSourceAgeMetric.Labels.ROUTE withValue route,
                    ShadowSourceAgeMetric.Labels.KIND withValue sample.kind,
                )
            }
            val id = event.probeId
            if (sample.kind == RecordKind.ROW && id != null && syntheticIdPattern.matches(id)) {
                shadowLogger.info(
                    key = route.name,
                    messageSupplier = { "Received a PTW Kafka shadow record" },
                    metadataSupplier = {
                        CustomLogDetails.metadata("shadow_route" to route.name, "shadow_probe_id" to id)
                    },
                )
            }
        }
    }
}
