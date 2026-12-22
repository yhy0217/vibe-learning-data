package com.faire.jobqueue

import com.faire.core.jobqueue.JobQueueService
import com.faire.core.lifecycle.FaireLifecycleIdleService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.inject.KInstallOnceModule

internal object NoopJobQueueModule : KInstallOnceModule() {
    override fun configure() {
        bind<JobQueueService>().to<NoopJobQueueService>()
    }

    @Singleton
    class NoopJobQueueService @Inject constructor() : FaireLifecycleIdleService(), JobQueueService
}
