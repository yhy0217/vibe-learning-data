package com.faire.catalogs.products.tax.classification.jobs

import com.faire.core.jobqueue.MqJob

internal data class AmtccClassificationDownloadJob(
    val filename: String,
) : MqJob
