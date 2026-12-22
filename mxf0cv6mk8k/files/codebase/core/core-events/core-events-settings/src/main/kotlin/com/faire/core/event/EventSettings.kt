package com.faire.core.event

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object EventSettings : ObjectSettingsCollectionDefinition(ProductArea.EVENTS) {
    val PUBLISH_COMMITTED_ENTITY_VERSION: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
            When true, [com.faire.core.event.PublishableEntityChangeEventListener] publishes the entity version that
            Hibernate committed for the triggering INSERT/UPDATE (read from the post-event state, matching
            [com.faire.ecl.EntityChangeLogListener]) instead of the in-memory `entity.version`.

            The in-memory value is incremented once per WriteSession write call by the cacheable-entity listener, so it
            can run ahead of the committed `@Version` column when multiple writes coalesce into a single UPDATE. When
            that inflated value is published, [com.faire.core.event.EntityChangedEventJobHandler] sees
            db.version < job.version and retries forever, so the entity never replicates downstream. Reading the
            committed state guarantees job.version == the committed row version.

            Scoped per service (by Kubernetes pod) so the fix can be rolled out one writing service at a time: the
            listener fires on every publishable entity write, and a NoIdentifier toggle has no stable way to limit that
            blast radius. Enable per service via `serviceAudience` in FSL.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Enable functionality to sleep and add a minimum delay duration when consuming events from other regions.
        
        Should be paired with MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
    )

    val MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS: ConfigurationSetting<Long, Unit>
        by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
        "Add a minimum delay duration to consume events from other regions from current time and event dispatched time.
            """.trimIndent(),
            defaultValue = 0L,
            defaultTestValue = 5_000L,
        )

    val ENABLE_BACKFILL_CHUNK_SPLIT: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
            When true, [com.faire.core.event.RealStreamEventDispatcher] splits backfill events into separate
            `consumeBatch` calls per backfill run for all eligible [com.faire.core.event.BatchEventConsumer]s on the
            service whose [com.faire.core.event.BackfillChunkSplitPolicy] is `SPLIT`, unless the stream is listed in
            `BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS`. While `SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK` is still
            populated, streams in that legacy allowlist continue to split when this flag is false; use
            `BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS` (for example `"*"`) to immediately stop splitting all streams,
            including legacy-allowlisted ones.
        """.trimIndent(),
        defaultValue = false,
    )

    val BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS: ServiceSetting<Set<String>> by serviceConfiguration(
        docs = """
            Emergency denylist of fully-resolved stream names (or "*" for all streams) for which
            [com.faire.core.event.RealStreamEventDispatcher] will not split backfill chunks, even when
            `ENABLE_BACKFILL_CHUNK_SPLIT` is true or the stream is listed in
            `SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK`.
        """.trimIndent(),
        defaultValue = setOf(),
        defaultTestValue = setOf(),
    )

    val BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Maximum number of `consumeBatch` calls a single chunk may be partitioned into when splitting via
            `ENABLE_BACKFILL_CHUNK_SPLIT`. If partitioning exceeds this cap,
            [com.faire.core.event.RealStreamEventDispatcher] falls back to a single unsplit call and increments
            `faire.event.consumer.backfill_split.cap_fallback`. Does not apply to streams split solely via the legacy
            `SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK` allowlist.
        """.trimIndent(),
        defaultValue = 5,
        defaultTestValue = 5,
    )

    val SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK: ServiceSetting<Set<String>> by serviceConfiguration(
        docs = """
            The set of stream (queue/topic) names for which [com.faire.core.event.RealStreamEventDispatcher]
            gives batch consumers each backfill run's events (`root_operation_type` "Backfill") in their own
            `consumeBatch` call, separate from live traffic, so writes run under the backfill's ROP. Single-event
            consumers are unaffected; they already run under each event's own ROP. A sharding key that also
            appears in live traffic or in another backfill run in the same chunk stays in the live call, so
            per-key order is kept. The special value "*" enables it for all streams on the service.

            Names must be the fully-resolved stream names (as seen at runtime, including any `proto_` or
            intra-service prefix). Scoped per consumer service (by Kubernetes pod), so control is on both
            axes: which service (the ServiceSetting audience) and which of its queues (this set). Enable via
            `serviceAudience` in FSL. Note: events with different keys in one chunk may be consumed out of
            order, so check the stream's batch consumers do not depend on cross-key order before enabling it.
        """.trimIndent(),
        defaultValue = setOf(),
        defaultTestValue = setOf(),
    )

    val BACKFILL_SPLIT_SHADOW_METRICS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Kill switch for the backfill split shadow metrics in [com.faire.core.event.RealStreamEventDispatcher].
            When true, every chunk that carries backfill events and has batch consumers records how each split
            strategy would partition it, on every stream. Dispatch is not affected either way. Delete together with
            the shadow metrics once a strategy is chosen for SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK.
        """.trimIndent(),
        defaultValue = true,
        defaultTestValue = true,
    )

    val THROW_ON_REPLICATED_ENTITY_WRITE: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
            This setting lets us opt out services from throwing an exception when a replicated entity is written
            outside of an event consumer. This helps us identify errant writes while avoiding outages 
            if the write is not covered by tests
        """.trimIndent(),
        defaultValue = true,
    )
}
