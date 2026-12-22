package com.faire.catalogs.localization.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.translator.client.MachineTranslationResult

internal data class BatchProcessMachineTranslationResultsJob(
    val machineTranslationResults: List<MachineTranslationResult>,
) : MqJob
