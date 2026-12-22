package com.faire.misk.persistence

import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DatabaseReadinessService

/**
 * Shared database startup lifecycle.
 *
 * Installed by [FaireMiskMysqlModule], [FaireMiskDualDbModule], and [CockroachDbModule].
 */
class DatabaseStartupModule : KAbstractModule() {
    override fun configure() {
        // The lifecycle adapter and job queue service should wait for database to start, but we don't always install a
        // database, so those dependencies are created here.
        install(InitializingServiceModule<DatabaseReadinessService>())
    }
}
