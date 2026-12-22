package com.faire.backfila.client

import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake [BackfillPauser] that records the ids of the backfills it was asked to pause.
 */
@Singleton
class FakeBackfillPauser @Inject constructor() : BackfillPauser, ResettableFake {
    val pausedBackfillIds = mutableListOf<Long>()

    override fun pauseBackfill(backfillId: Long) {
        pausedBackfillIds.add(backfillId)
    }

    override fun reset() {
        pausedBackfillIds.clear()
    }
}
