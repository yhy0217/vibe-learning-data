package com.faire.backfila.client

import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import com.faire.backfila.client.internal.BoundingRangeStrategy
import com.faire.backfila.client.internal.UnshardedHibernateBoundingRangeStrategy
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor

/**
 * A simple unsharded partition provider that uses a single Backfila partition.
 */
class UnshardedPartitionProvider(
    private val transactor: Transactor,
    private val useReplica: Boolean = false,
) : PartitionProvider {
    override fun <T> transaction(partitionName: String, task: (ReadSession) -> T): T {
        return if (useReplica) {
            transactor.callReplicaReadOnly(block = task)
        } else {
            transactor.callPrimaryReadOnly(block = task)
        }
    }

    override fun <E : DbEntity, Pkey : Any, Param : Any> boundingRangeStrategy(): BoundingRangeStrategy<E, Pkey, Param> {
        return UnshardedHibernateBoundingRangeStrategy(this)
    }

    override fun <Pkey : Any, Param : Any> createForBackfill(
        backfill: Backfill<*, Pkey, Param>,
        primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
        request: PrepareBackfillRequest,
        config: BaseBackfillConfig<Param>,
    ): List<PrepareBackfillResponse.Partition> {
        return listOf(
            simpleBoundedPartition(
                backfill = backfill,
                primaryKeyCursorAdapter = primaryKeyCursorAdapter,
                requestedRange = request.range,
                partitionName = "single",
                config = config,
            ),
        )
    }
}
