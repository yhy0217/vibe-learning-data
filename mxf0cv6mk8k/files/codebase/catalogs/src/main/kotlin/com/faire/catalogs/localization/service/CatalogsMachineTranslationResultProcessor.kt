package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.jobs.BatchProcessMachineTranslationResultsJob
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.CATALOGS_MACHINE_TRANSLATION_RESULTS_JOB_PUBLISHING_BATCH_SIZE
import com.faire.core.jobqueue.JobPublisher
import com.faire.settings.Settings
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.MachineTranslationResultProcessor
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsMachineTranslationResultProcessor @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : MachineTranslationResultProcessor() {

    @Trace
    override fun consumeBatch(machineTranslationResults: List<MachineTranslationResult>) {
        if (machineTranslationResults.isEmpty()) return

        val batchSize = settings.get(CATALOGS_MACHINE_TRANSLATION_RESULTS_JOB_PUBLISHING_BATCH_SIZE)
        jobPublisher.publishInBatch(
            machineTranslationResults.chunked(batchSize).map { BatchProcessMachineTranslationResultsJob(it) },
        )
    }
}
