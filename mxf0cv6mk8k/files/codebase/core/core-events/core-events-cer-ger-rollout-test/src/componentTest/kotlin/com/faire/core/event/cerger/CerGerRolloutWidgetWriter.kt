package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.inject.ActionScoper
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DatabaseType
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Writes to the post-rollout publishing service.
 *
 * The generic event replication listener reads the primary database from the action-scoped [DatabaseSelector] to decide
 * which way to replicate, so writes have to happen inside an action scope the way a request would.
 */
@Singleton
internal class CerGerRolloutWidgetWriter @Inject internal constructor(
    private val transactor: Transactor,
    private val actionScoper: ActionScoper,
    private val databaseSelector: ActionScoped<DatabaseSelector>,
) {
    fun write(token: Token<TEST_TYPE>, name: String): Id<DbCerGerRolloutWidget> {
        return actionScoper.with(mapOf()) {
            databaseSelector.get().setDatabase(DatabaseType.MYSQL, config = CerGerRolloutMigrationConfiguration)
            transactor.callPrimary { session ->
                session.save(DbCerGerRolloutWidget(token = token, name = name)).id
            }
        }
    }

    /**
     * Updates a widget already written by [write]. Hibernate increments `@Version` on its own here,
     * so tests that need `event.version` above the seeded `sourceVersion = 0` can get it honestly
     * instead of pre-assigning a version before insert.
     */
    fun update(id: Id<DbCerGerRolloutWidget>, name: String) {
        actionScoper.with(mapOf()) {
            databaseSelector.get().setDatabase(DatabaseType.MYSQL, config = CerGerRolloutMigrationConfiguration)
            transactor.callPrimary { session ->
                val widget = session.load(id)
                widget.name = name
                session.update(widget)
            }
        }
    }
}
