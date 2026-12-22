package com.faire.backfila.client

/**
 * Pauses a running backfill.
 */
interface BackfillPauser {
    fun pauseBackfill(backfillId: Long)
}
