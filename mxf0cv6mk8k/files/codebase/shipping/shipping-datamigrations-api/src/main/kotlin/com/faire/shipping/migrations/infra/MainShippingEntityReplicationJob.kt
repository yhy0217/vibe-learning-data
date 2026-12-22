package com.faire.shipping.migrations.infra

import com.faire.core.jobqueue.AlwaysRunInTests
import com.faire.persistence.GerReplicationJob
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.GerReplicationPayload

/**
 * Main shipping GER SQS envelope for [MainShippingDbMigrationConfiguration].
 *
 * Distinct from other services' [GerReplicationJob] wrappers so
 * [com.faire.core.jobqueue.RealJobPublisher] can route this configuration to its own queue.
 */
@AlwaysRunInTests("GER must keep MySQL and CockroachDB state synchronized in tests without @RunJobs")
internal data class MainShippingEntityReplicationJob(
    override val payload: GerReplicationPayload,
) : GerReplicationJob()

internal object MainShippingEntityReplicationJobType : GerReplicationJobType {
    override val jobClass: Class<out GerReplicationJob> =
        MainShippingEntityReplicationJob::class.java

    override fun wrap(payload: GerReplicationPayload): GerReplicationJob =
        MainShippingEntityReplicationJob(payload)
}
