package com.faire.misk.healthchecks

import com.faire.core.status.DatabaseStatusChecker
import com.faire.core.status.ReadyStatusCheck
import jakarta.inject.Inject
import misk.healthchecks.HealthCheck
import misk.healthchecks.HealthStatus

/** A [HealthCheck] that becomes ready when we can connect to database. */
class DatabaseHealthCheck @Inject internal constructor(
    private val databaseStatusChecker: DatabaseStatusChecker,
) : HealthCheck {
    override fun status(): HealthStatus {
        return databaseStatusChecker.readyStatus().toHealthStatus()
    }

    private fun ReadyStatusCheck.toHealthStatus(): HealthStatus {
        return if (this.isReady()) {
            HealthStatus.healthy(message)
        } else {
            HealthStatus.unhealthy(message)
        }
    }
}
