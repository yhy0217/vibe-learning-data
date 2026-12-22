package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule
import com.google.common.util.concurrent.MoreExecutors
import com.google.inject.Module
import com.google.inject.util.Modules
import java.util.concurrent.ExecutorService

object TestTicketedJobModule : Module by Modules.override(RealTicketedJobsModule).with(
    object : KAbstractModule() {
        override fun configure() {
            bind<ExecutorService>()
                .annotatedWith<ForJobTicketDeleter>()
                .toInstance(MoreExecutors.newDirectExecutorService())
        }
    },
)
