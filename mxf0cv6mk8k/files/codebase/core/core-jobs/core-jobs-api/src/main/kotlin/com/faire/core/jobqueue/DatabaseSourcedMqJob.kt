package com.faire.core.jobqueue

import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DatabaseType

/**
 * A job published from inside a database transaction that must be handled against the same
 * database that transaction committed to.
 *
 * Implementors MUST declare `override val sourceDatabaseType: DatabaseType? = null` and
 * `override val sourceCustomTransactorId: CustomTransactorId? = null` as nullable properties with
 * null defaults. A non-null default is filled in by Gson for in-flight messages serialized before
 * the field existed, which routes them to a database the consuming service may not have bound
 * (see Faire/backend#303045).
 *
 * Handlers resolve the [com.faire.persistence.Transactor] for a job via
 * `JobDatabaseRouter.withSourceDatabase` in `core-persistence`: a non-null
 * [sourceCustomTransactorId] uses that custom transactor, otherwise a null [sourceDatabaseType]
 * uses the service's default transactor, a bound type uses that transactor, and an unbound type
 * or custom transactor throws.
 */
interface DatabaseSourcedMqJob : MqJob {
    val sourceDatabaseType: DatabaseType?

    /** The custom transactor whose transaction published this job, or null for the default transactor. */
    val sourceCustomTransactorId: CustomTransactorId?
}
