package com.faire.backfila.client

import app.cash.backfila.protos.clientservice.KeyRange
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import com.faire.backfila.client.internal.BoundingRangeStrategy
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import org.hibernate.criterion.Projections

/**
 * Provides connectivity to a singleton database or a set of database shards.
 */
interface PartitionProvider {
    fun <T> transaction(partitionName: String, task: (ReadSession) -> T): T

    fun <E : DbEntity, Pkey : Any, Param : Any> boundingRangeStrategy(): BoundingRangeStrategy<E, Pkey, Param>

    fun <Pkey : Any, Param : Any> createForBackfill(
        backfill: Backfill<*, Pkey, Param>,
        primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
        request: PrepareBackfillRequest,
        config: BaseBackfillConfig<Param>,
    ): List<PrepareBackfillResponse.Partition>

    /**
     * Creates a partition with either the provided range, or min/max of the primary key in the table as the range.
     */
    fun <Pkey : Any, Param : Any> simpleBoundedPartition(
        backfill: Backfill<*, Pkey, Param>,
        primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
        requestedRange: KeyRange?,
        partitionName: String,
        config: BaseBackfillConfig<Param>,
    ): PrepareBackfillResponse.Partition {
        if (requestedRange?.start != null && requestedRange.end != null) {
            return PrepareBackfillResponse.Partition.Builder()
                .partition_name(partitionName)
                .backfill_range(requestedRange)
                .estimated_record_count(null)
                .build()
        }
        val keyRange = transaction(partitionName) { session ->
            val pkeyProperty = backfill.primaryKeyHibernateName(config)
            val minmax = session.createCriteria(backfill.entityClass(config))
                .setProjection<Array<Pkey?>>(
                    Projections.projectionList()
                        .add(Projections.min(pkeyProperty))
                        .add(Projections.max(pkeyProperty)),
                )
                .uniqueResult()!!

            val min = minmax[0]
            val max = minmax[1]
            if (min == null) {
                // Empty table, no work to do for this partition.
                KeyRange.Builder().build()
            } else {
                KeyRange.Builder()
                    .start(requestedRange?.start ?: primaryKeyCursorAdapter.toByteString(min))
                    .end(requestedRange?.end ?: primaryKeyCursorAdapter.toByteString(max!!))
                    .build()
            }
        }
        return PrepareBackfillResponse.Partition.Builder()
            .partition_name(partitionName)
            .backfill_range(keyRange)
            .estimated_record_count(null)
            .build()
    }
}
