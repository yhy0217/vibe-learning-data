package com.faire.core.jobqueue

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.tasks.RecoveryMethod.NEXT_SCHEDULED_RUN
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.google.inject.Provides
import java.time.Duration
import java.util.concurrent.ExecutorService

@OptIn(PersistenceInternal::class)
internal object RealTicketedJobsModule : KAbstractModule() {
    override fun configure() {
        bind<JobTicketMaster>().to<RealJobTicketMaster>()
        MultiTransactorUtil.bindEntityToAllTransactors<DbJobTicket>(binder())

        install(
            TaskConfiguration.builder<JobTicketDeleterTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withDelay(Duration.ofSeconds(30))
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(1L))
                .recoveryMethod(NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(JobTicketReplicaTransactionCheckModule)
    }

    @Provides
    @ForJobTicketDeleter
    internal fun provideJobTicketDeleterExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newSingleThreadFixedExecutor("job-ticket-deleter")
    }
}

// TODO(robert.ma): Can we make this internal?
object NoopTicketedJobsModule : KAbstractModule() {
    override fun configure() {
        bind<JobTicketMaster>().to<NoopJobTicketMaster>()
    }
}
