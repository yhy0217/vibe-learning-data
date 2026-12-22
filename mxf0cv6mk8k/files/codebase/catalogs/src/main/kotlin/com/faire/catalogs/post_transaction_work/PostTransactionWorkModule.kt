package com.faire.catalogs.post_transaction_work

import com.faire.core.lifecycle.StartingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.Multibinder

/**
 * Binds the durable post-transaction work infrastructure: store, connection scope, worker
 * service, the backlog sampler that feeds the backlog gauges, and the backstop scavenger that
 * sweeps buckets no lease owner currently holds.
 *
 * Queue configs are registered through [PostTransactionWorkQueueModule] by feature modules
 * that own specific work queues. This module installs the shared runtime that consumes them.
 *
 * The polling services only run on job-running pods. On the RPC tier (catalogs-web, [runJobs] is
 * false) they could never acquire a lease, so they are not installed there at all, matching how the
 * lease and task runtimes are gated. The store and queue-config multibinder stay unconditional so
 * web can still publish work rows.
 */
class PostTransactionWorkModule(
    private val runJobs: Boolean,
) : KAbstractModule() {
    override fun configure() {
        install(PostTransactionWorkStoreModule)

        // Ensure the multibinder exists even when no queue configs are registered yet,
        // so the service can inject an empty set without a Guice error. The element type must be the
        // wildcard PostTransactionWorkQueueConfig<*> so the set key matches the service's injection
        // point (Set<PostTransactionWorkQueueConfig<*>>); a raw-class binder is a different Guice key.
        Multibinder.newSetBinder(binder(), object : TypeLiteral<PostTransactionWorkQueueConfig<*>>() {})

        if (runJobs) {
            install(StartingServiceModule<PostTransactionWorkService>())
            install(StartingServiceModule<PostTransactionWorkBacklogSamplerService>())
            install(StartingServiceModule<PostTransactionWorkScavengerService>())
        }
    }
}
