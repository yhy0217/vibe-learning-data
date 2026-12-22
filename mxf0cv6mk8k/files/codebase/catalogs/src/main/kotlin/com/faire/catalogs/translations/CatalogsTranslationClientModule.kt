package com.faire.catalogs.translations

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.localization.BatchProcessMachineTranslationResultsJobHandler
import com.faire.catalogs.localization.WriteMachineTranslationToDynamoJob
import com.faire.catalogs.localization.WriteMachineTranslationToDynamoJobHandler
import com.faire.catalogs.localization.backfill.CatalogsFixStuckTranslationsBackfill
import com.faire.catalogs.localization.backfill.CatalogsReRequestStuckTranslationsBackfill
import com.faire.catalogs.localization.backfill.CatalogsRetranslateBackfill
import com.faire.catalogs.localization.backfill.CatalogsUpdateMistranslatedStringsBackfill
import com.faire.catalogs.localization.jobs.BatchProcessMachineTranslationResultsJob
import com.faire.catalogs.localization.service.CatalogsDedupeTranslationProvider
import com.faire.catalogs.localization.service.CatalogsLocalizableEntityClassByTableNameProvider
import com.faire.catalogs.localization.service.CatalogsMachineTranslationResultProcessor
import com.faire.catalogs.localization.service.CatalogsTranslationRequestService
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.translator.client.AsyncTranslationClientModule
import com.faire.translator.client.HumanTranslationResultProcessor
import com.faire.translator.client.LocalTranslationProvider
import com.faire.translator.client.MachineTranslationResultProcessor
import com.faire.translator.client.TranslationOwnerSourceChecker
import com.faire.translator.client.human_translations.HumanTranslationService
import com.faire.translator.client.human_translations.LocalizableEntityClassByTableNameProvider
import com.faire.translator.client.human_translations.NoopHumanTranslationResultProcessor
import com.faire.translator.client.human_translations.NoopHumanTranslationService
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.faire.translator.client.util.RealTranslationOwnerSourceChecker
import com.faire.vendor.amazon.AmazonTranslateModule
import com.faire.vendor.amazon.FakeAmazonTranslateModule

class CatalogsTranslationClientModule(
    private val bindRealAmazonTranslateModule: Boolean,
) : KAbstractModule() {
    override fun configure() {
        install(AsyncTranslationClientModule(bindBackfills = true, writesToDynamo = true))
        bindSet<LocalTranslationProvider> {
            to<CatalogsDedupeTranslationProvider>()
        }

        bind<TranslationRequestService>().to<CatalogsTranslationRequestService>()
        bind<TranslationOwnerSourceChecker>().to<RealTranslationOwnerSourceChecker>()
        bind<MachineTranslationResultProcessor>().to<CatalogsMachineTranslationResultProcessor>()
        bind<HumanTranslationResultProcessor>().to<NoopHumanTranslationResultProcessor>()
        bind<HumanTranslationService>().to<NoopHumanTranslationService>()
        bind<LocalizableEntityClassByTableNameProvider>().to<CatalogsLocalizableEntityClassByTableNameProvider>()

        install(BackfillModule.create<CatalogsRetranslateBackfill>())
        install(BackfillModule.create<CatalogsFixStuckTranslationsBackfill>())
        install(S3DatasourceBackfillModule.create<CatalogsReRequestStuckTranslationsBackfill>())
        install(S3DatasourceBackfillModule.create<CatalogsUpdateMistranslatedStringsBackfill>())

        install(
            AmazonSqsQueueConfig
                .builder<BatchProcessMachineTranslationResultsJob>()
                .queueName("batch-process-machine-translation-results")
                .handlerClass<BatchProcessMachineTranslationResultsJobHandler>()
                .consumersPerWorker(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<WriteMachineTranslationToDynamoJob>()
                .queueName("catalogs-write-machine-translations-to-dynamo")
                .handlerClass<WriteMachineTranslationToDynamoJobHandler>()
                .consumersPerWorker(3)
                .buildModule(),
        )

        if (bindRealAmazonTranslateModule) {
            install(AmazonTranslateModule)
        } else {
            install(FakeAmazonTranslateModule)
        }
    }
}
