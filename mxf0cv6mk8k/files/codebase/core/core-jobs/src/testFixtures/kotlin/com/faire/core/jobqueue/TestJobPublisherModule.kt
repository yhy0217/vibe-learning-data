package com.faire.core.jobqueue

import com.faire.common.test.ResettableFake
import com.faire.core.jobqueue.amazonsqs.JobQueueEmptyMapBindingsModule
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.jobqueue.TestJobPublisher

internal class BaseTestJobPublisherModule(
    private val useExecutor: Boolean = false,
) : InstallOnceModule() {
    override fun configure() {
        if (useExecutor) {
            bind<TestJobProcessor>().to<ExecutorTestJobProcessor>()
        } else {
            bind<TestJobProcessor>().to<SynchronousTestJobProcessor>()
        }
        requireBinding(JobPublisher::class.java)
        install(JobQueueEmptyMapBindingsModule)
        bindSet<SeedMapFilter> {}
    }
}

class TestJobPublisherModule(
    private val useExecutor: Boolean = false,
) : InstallOnceModule() {
    override fun configure() {
        install(BaseTestJobPublisherModule(useExecutor))
        bind<JobPublisher>().to<TestJobPublisher>()
        bindSet<ResettableFake> { to<TestJobPublisher>() }
    }
}
