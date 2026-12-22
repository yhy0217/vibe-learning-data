package com.faire.core.jobqueue

import com.faire.core.inject.DefaultEmptyOptionalSeedDataTransformer
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.TransactorHook
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import misk.scope.SeedDataTransformer
import java.util.Optional

internal object JobTicketReplicaTransactionCheckModule : KAbstractModule() {
    override fun configure() {
        bindSet<TransactorHook> {
            to<JobTicketCheckReplicaTransactorHook>()
        }
        bindSet<SeedDataTransformer> {
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<JobTicket>() {})
        }

        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindSeedData(object : TypeLiteral<Optional<JobTicket>>() {})
            }
        })
    }
}
