package com.faire.catalogs.taxonomy.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob

@DataSciencePublishedJob
data class ImportProductTaxonomyAttributeValueJob(
    val productToken: String,
    val attributeToken: String,
    val value: String,
    /** DS model version that produced this value. Logged for auditability; not persisted. */
    val modelVersion: String?,
) : MqJob
