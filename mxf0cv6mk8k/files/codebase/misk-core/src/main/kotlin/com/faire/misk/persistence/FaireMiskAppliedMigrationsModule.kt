package com.faire.misk.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.hibernate.query.Query
import java.net.HttpURLConnection

class FaireMiskAppliedMigrationsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ListAppliedMigrationsAction>())
    }

    @Singleton
    @TagProductArea(ProductArea.AWS_INFRA)
    internal class ListAppliedMigrationsAction @Inject constructor(
        private val transactor: Transactor,
    ) : WebAction {
        @Get("/applied-migrations")
        @ResponseContentType(MediaTypes.APPLICATION_JSON)
        @Unauthenticated
        fun listAppliedMigrations(): Response<List<Long>> {
            val appliedMigrations = getAppliedMigrations()

            return Response(
                body = appliedMigrations,
                statusCode = HttpURLConnection.HTTP_OK,
            )
        }

        private fun getAppliedMigrations(): List<Long> {
            return transactor.callReplicaReadOnly { session ->
                @Suppress("UNCHECKED_CAST")
                val query = session
                    .hibernateSession()
                    .createNativeQuery("SELECT version FROM schema_version") as Query<String>

                query.list().asSequence()
                    .map { it.toLong() }
                    .sorted()
                    .toList()
            }
        }
    }
}
