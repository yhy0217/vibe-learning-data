package com.faire.catalogs.pricing_parity.ingestion.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.google.gson.annotations.SerializedName

@DataSciencePublishedJob
data class IngestMsrpViolationBrandBatchJob(
    @SerializedName("runId")
    val runId: String,
    @SerializedName("brandToken")
    val brandToken: String,
    @SerializedName("schemaVersion")
    val schemaVersion: Int,
    @SerializedName("s3Bucket")
    val s3Bucket: String,
    @SerializedName("s3Prefix")
    val s3Prefix: String,
    @SerializedName("issueCount")
    val issueCount: Int,
) : MqJob
