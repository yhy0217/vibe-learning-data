package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.AllJobHandlersModule
import com.faire.core.misk.inject.KAbstractModule

object JobQueueEmptyMapBindingsModule : KAbstractModule() {
    override fun configure() {
        install(AllJobHandlersModule)

        AmazonSqsQueueInstallerModule.configMapBinder(binder())
        AmazonSqsQueueInstallerModule.handlersMapBinder(binder())
        AmazonSqsQueueInstallerModule.jobsPendingPublishPreprocessorMapBinder(binder())
    }
}
