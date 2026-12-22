package com.faire.backfila.client

import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Default [BackfillPauser] used when no real Backfila service is reachable, such as in local development.
 */
@Singleton
internal class NoopBackfillPauser @Inject constructor() : BackfillPauser {
    override fun pauseBackfill(backfillId: Long) = Unit
}
