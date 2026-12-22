package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.settings.DefaultSettingsModule
import com.google.inject.Module

internal class AmazonSqsConsumerTestModule(
    private val jobConfig: AmazonSqsQueueConfig<*> = PRIORITY_JOB_CONFIG,
    private val settingsModule: Module? = DefaultSettingsModule(),
) : KAbstractModule() {
    override fun configure() {
        install(AmazonSqsTestModule(useDirectExecutor = false))
        install(AmazonSqsQueueInstallerModule(jobConfig))
        if (settingsModule != null) {
            install(settingsModule)
            install(TestSessionDataProviderForJobsModule)
        }
        install(NoopTicketedJobsModule)
        install(NoopLeaseModule)
    }

    companion object {

        internal class PriorityTestJob(
            status: JobRun = JobRun.done(),
            x: Int = 0,
            s: String = "",
            someInnerThing: Inner? = null,
            camelCase: String = "",
            sleep: Long = 0,
            entityId: Id<DbEntity>? = null,
        ) : TestJob(status, x, s, someInnerThing, camelCase, sleep, entityId)

        internal val PRIORITY_JOB_CONFIG = AmazonSqsQueueConfig(
            queueName = "priority-test",
            jobClass = PriorityTestJob::class.java,
            handlerClass = TestJobHandler::class.java,
            messageDelayMillis = 1L,
        )
    }
}
