package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExternalEventStream
import com.faire.core.event.KafkaCluster
import com.faire.core.event.KafkaClusterTarget
import com.google.gson.annotations.SerializedName
import java.time.Duration
import java.time.Instant

internal sealed class PtwShadowEvent : Event {
    @SerializedName("probe_id")
    val probeId: String? = null

    @SerializedName("__crdb__")
    val metadata: Metadata? = null

    override fun shardingKey(): String = probeId.orEmpty()

    fun sample(now: Instant): Sample {
        val timestamps = metadata ?: return Sample(RecordKind.INVALID)
        val (kind, hlc) = when {
            timestamps.updated != null && timestamps.resolved == null && !probeId.isNullOrBlank() ->
                RecordKind.ROW to timestamps.updated
            timestamps.resolved != null && timestamps.updated == null && probeId == null ->
                RecordKind.RESOLVED to timestamps.resolved
            else -> return Sample(RecordKind.INVALID)
        }
        val nanos = hlc.substringBefore('.').toLongOrNull()?.takeIf { it > 0 } ?: return Sample(RecordKind.INVALID)
        val source = Instant.ofEpochMilli(nanos / 1_000_000)
        val age = Duration.between(source, now)
        return if (age.isNegative) Sample(RecordKind.CLOCK_SKEW) else Sample(kind, age.toMillis())
    }

    data class Metadata(val updated: String? = null, val resolved: String? = null)

    data class Sample(val kind: RecordKind, val ageMillis: Long? = null)
}

@EventStreamName("catalogs_ptw_shadow_alpha_events")
@ExternalEventStream
@KafkaClusterTarget(KafkaCluster.CORE)
internal class PtwShadowAlphaEvent : PtwShadowEvent()

@EventStreamName("catalogs_ptw_shadow_beta_events")
@ExternalEventStream
@KafkaClusterTarget(KafkaCluster.CORE)
internal class PtwShadowBetaEvent : PtwShadowEvent()

internal enum class RecordKind { ROW, RESOLVED, INVALID, CLOCK_SKEW }
