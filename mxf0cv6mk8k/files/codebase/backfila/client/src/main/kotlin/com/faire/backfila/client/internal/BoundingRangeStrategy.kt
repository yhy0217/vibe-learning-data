package com.faire.backfila.client.internal

import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PrimaryKeyCursorAdapter
import com.faire.persistence.DbEntity

/**
 * Tells backfila how to compute the full backfill range.
 */
interface BoundingRangeStrategy<E : DbEntity, Pkey : Any, Param : Any> {
    /**
     * Computes a bound of size request.scan_size, to get a set of records that can be scanned for
     * records that match the criteria.
     * Returns null if there is are no more records left in the table.
     */
    fun computeBoundingRangeMax(
        backfill: Backfill<E, Pkey, Param>,
        partitionName: String,
        previousEndKey: Pkey?,
        backfillRangeStart: Pkey,
        backfillRangeEnd: Pkey,
        scanSize: Long?,
        primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
        config: BackfillConfig<Param>,
    ): Pkey?
}
