package com.faire.catalogs.localization

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.localization.backfill.EnglishOverrideMachineTranslatedFieldBackfill
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule

internal object MachineTranslatedFieldModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<MachineTranslatedFieldJob>()
                .queueName("machine-translated-field")
                .handlerClass<MachineTranslatedFieldJobHandler>()
                .consumersPerWorker(2)
                .buildModule(),
        )
        install(BackfillModule.create<EnglishOverrideMachineTranslatedFieldBackfill>())
    }
}
